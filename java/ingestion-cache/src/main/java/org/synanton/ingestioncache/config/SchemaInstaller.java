package org.synanton.ingestioncache.config;

import com.datastax.oss.driver.api.core.CqlSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SchemaInstaller {

    private static final Logger log = LoggerFactory.getLogger(SchemaInstaller.class);
    private static final int SCHEMA_INSTALL_WORKERS = 8;
    private static final Pattern TABLE_STATEMENT = Pattern.compile(
            "^(?:CREATE TABLE(?: IF NOT EXISTS)?|ALTER TABLE)\\s+([A-Za-z0-9_.]+).*$",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static final String[] MIGRATIONS = {
        "cql/V1__baseline.cql",
        "cql/V2_1__kafka_outbox.cql",
        "cql/V3__chunk_provenance.cql",
        "cql/V4__ingest_usage.cql",
        "cql/V5__chunk_citation.cql",
        "cql/V6__chunk_classification.cql",
        "cql/V7__annotations.cql",
        "cql/V8__chunk_hierarchy.cql",
        "cql/V9__source_lifecycle.cql",
        "cql/V10__content_cache_reference.cql",
        "cql/V11__durable_ingestion_workflows.cql",
        "cql/V12__knowledge_processing_runs.cql",
        "cql/V13__chunk_source_version_sets.cql",
        "cql/V14__chunk_source_version_junction.cql",
        "cql/V15__operation_details.cql",
        "cql/V16__ewp2_envelope.cql",
        "cql/V17__extraction_request_outbox.cql",
        "cql/V18__extraction_consumer.cql",
        "cql/V19__extraction_graph_status.cql",
        "cql/V20__chunk_document_offsets.cql",
        "cql/V21__graph_retry.cql",
        "cql/V22__resolution_status.cql",
        "cql/V23__relation_promotion.cql",
        "cql/V24__resolution_reason.cql",
        "cql/V25__consumer_claims.cql",
        "cql/V26__resolution_search_generation.cql",
        "cql/V27__source_revision_identity.cql",
        "cql/V28__relation_promotion_identity.cql",
        "cql/V29__source_activation.cql",
        "cql/V30__ingestion_activation.cql",
        "cql/V31__promotion_ownership.cql",
        "cql/V32__consumer_ownership_heartbeat.cql",
        "cql/V33__extraction_provider_config.cql",
        "cql/V34__quarantine_persistence.cql",
        "cql/V35__extraction_prompt_provenance.cql",
        "cql/V36__quarantine_audit.cql",
        "cql/V37__extraction_cache_entries.cql",
        "cql/V38__compliance_deletion_audit.cql",
        "cql/V39__generation_ontology_provenance.cql",
        "cql/V40__gateway_extraction_provenance.cql",
        "cql/V41__project_release_provenance.cql",
        "cql/V42__ontology_binding_provenance.cql",
        "cql/V43__ontology_binding_identity_provenance.cql",
    };

    public static void install(CqlSession session) {
        log.info("Installing ingestion_cache schema...");
        List<String> preStatements = new ArrayList<>();
        Map<String, List<String>> tableStatements = new LinkedHashMap<>();
        for (String path : MIGRATIONS) {
            for (String statement : statements(path)) {
                String table = tableName(statement);
                if (table == null) {
                    preStatements.add(statement);
                } else {
                    tableStatements.computeIfAbsent(table, ignored -> new ArrayList<>()).add(statement);
                }
            }
        }
        for (String statement : preStatements) {
            executeLogged(session, statement);
        }
        if (!tableStatements.isEmpty()) {
            // Each table's CREATE/ALTER sequence stays ordered on one worker, while
            // independent tables run concurrently. Start the longest chains first
            // so the tail of the batch is minimized.
            List<Map.Entry<String, List<String>>> tables = new ArrayList<>(tableStatements.entrySet());
            tables.sort(Map.Entry.<String, List<String>>comparingByValue(
                    Comparator.comparingInt(List::size)).reversed());
            ExecutorService executor = Executors.newFixedThreadPool(
                    Math.min(SCHEMA_INSTALL_WORKERS, tables.size()), runnable -> {
                        Thread thread = new Thread(runnable, "cassandra-schema-install");
                        thread.setDaemon(true);
                        return thread;
                    });
            List<Future<?>> futures = new ArrayList<>();
            try {
                for (Map.Entry<String, List<String>> entry : tables) {
                    futures.add(executor.submit(() -> {
                        for (String statement : entry.getValue()) {
                            executeLogged(session, statement);
                        }
                    }));
                }
                for (Future<?> future : futures) {
                    try {
                        future.get();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(
                                "Cassandra schema installation interrupted", interrupted);
                    } catch (ExecutionException failure) {
                        Throwable cause = failure.getCause();
                        if (cause instanceof RuntimeException runtime) {
                            throw runtime;
                        }
                        throw new IllegalStateException("Cassandra schema installation failed", cause);
                    }
                }
            } finally {
                executor.shutdownNow();
            }
        }
        log.info("ingestion_cache schema installed");
    }

    private static String tableName(String statement) {
        Matcher matcher = TABLE_STATEMENT.matcher(statement);
        return matcher.matches() ? matcher.group(1) : null;
    }

    private static List<String> statements(String path) {
        String cql;
        try {
            var resource = new ClassPathResource(path);
            cql = resource.getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("CQL migration not found, skipping: {}", path);
            return List.of();
        }
        // Strip full-line `--` comments BEFORE splitting: a semicolon inside a
        // comment (e.g. V7's header) would otherwise split a statement mid-text and
        // silently skip the migration (YDB-POC-035 finding: annotations never applied).
        // Limitation: `--` inside string literals is not handled — none of the
        // bundled migrations contain any.
        String uncommented =
                Arrays.stream(cql.split("\n"))
                        .filter(line -> !line.trim().startsWith("--"))
                        .collect(java.util.stream.Collectors.joining("\n"));
        return Arrays.stream(uncommented.split(";"))
            .map(String::trim)
            .filter(statement -> !statement.isBlank())
            .toList();
    }

    private static void executeLogged(CqlSession session, String statement) {
        try {
            session.execute(statement + ";");
        } catch (Exception failure) {
            log.warn("CQL statement failed (may already exist): {}", failure.getMessage());
        }
    }
}

package org.synanton.ingestioncache.config;

import com.datastax.oss.driver.api.core.CqlSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public class SchemaInstaller {

    private static final Logger log = LoggerFactory.getLogger(SchemaInstaller.class);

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
    };

    public static void install(CqlSession session) {
        log.info("Installing ingestion_cache schema...");
        for (String path : MIGRATIONS) {
            runScript(session, path);
        }
        log.info("ingestion_cache schema installed");
    }

    private static void runScript(CqlSession session, String path) {
        String cql;
        try {
            var resource = new ClassPathResource(path);
            cql = resource.getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("CQL migration not found, skipping: {}", path);
            return;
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
        Arrays.stream(uncommented.split(";"))
            .map(String::trim)
            .filter(s -> !s.isBlank())
            .forEach(stmt -> {
                try {
                    session.execute(stmt + ";");
                } catch (Exception e) {
                    log.warn("CQL statement failed (may already exist): {}", e.getMessage());
                }
            });
    }
}

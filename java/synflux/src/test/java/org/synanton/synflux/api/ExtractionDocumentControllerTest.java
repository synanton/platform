package org.synanton.synflux.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.synanton.common.tenant.TenantContext;
import org.synanton.ingestioncache.client.IngestionCacheClient;
import org.synanton.ingestioncache.compliance.ComplianceDeletionException;
import org.synanton.ingestioncache.compliance.ComplianceDeletionStore;
import org.synanton.ingestioncache.domain.ExtractionResultRow;
import org.synanton.ingestioncache.domain.SourceVersionRow;
import org.synanton.ingestioncache.quarantine.QuarantineGeneration;
import org.synanton.ingestioncache.quarantine.QuarantineRecord;
import org.synanton.ingestioncache.quarantine.QuarantineStore;

class ExtractionDocumentControllerTest {

    private static final String TENANT = "tenant-a";
    private static final String CONNECTOR = "upload";
    private static final String SOURCE = "source-a";
    private static final String RESOURCE = "doc.txt";
    private static final UUID VERSION = UUID.randomUUID();
    private static final UUID CONTENT = UUID.randomUUID();
    private static final UUID GENERATION = UUID.randomUUID();

    private IngestionCacheClient cache;
    private QuarantineStore quarantine;
    private ComplianceDeletionStore complianceDeletion;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        cache = mock(IngestionCacheClient.class);
        quarantine = mock(QuarantineStore.class);
        complianceDeletion = mock(ComplianceDeletionStore.class);
        mvc = MockMvcBuilders.standaloneSetup(
                new ExtractionDocumentController(cache, quarantine, complianceDeletion)).build();
        TenantContext.setAnonymous(TENANT);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void returnsResultsQuarantineAndProvenance() throws Exception {
        Instant now = Instant.parse("2026-11-24T00:00:00Z");
        when(cache.readSourceVersion(TENANT, CONNECTOR, SOURCE, RESOURCE, VERSION))
                .thenReturn(Optional.of(new SourceVersionRow(TENANT, CONNECTOR, SOURCE, RESOURCE,
                        VERSION, "digest", "rev", now, CONTENT, UUID.randomUUID(), "ref")));
        when(quarantine.currentGeneration(TENANT, VERSION)).thenReturn(Optional.of(GENERATION));
        when(quarantine.generations(TENANT, VERSION)).thenReturn(List.of(
                QuarantineGeneration.staged(TENANT, VERSION, GENERATION, "doc",
                        "extraction-v2", "a".repeat(64), "b".repeat(64), "model", "rev", now,
                        UUID.randomUUID(), "release-1", "c".repeat(64),
                        "project-release-1", "sha256:" + "e".repeat(64),
                        "it-books", "EXPLICIT_PROJECT_RELEASE")));
        when(quarantine.records(TENANT, VERSION)).thenReturn(List.of(
                QuarantineRecord.open(TENANT, VERSION, GENERATION, 0, 1, "SCHEMA",
                        "STRUCTURAL", "bad line", "d".repeat(64), "{bad}", now)));
        when(cache.listExtractionResults(TENANT, CONTENT)).thenReturn(List.of(
                new ExtractionResultRow(TENANT, CONTENT, 0, VERSION,
                        "[{\"surfaceForm\":\"Acme\"}]", "[]", now, "extraction-v2",
                        "a".repeat(64), null, null, null, GENERATION)));

        mvc.perform(get("/v1/extraction/documents")
                        .param("connectorId", CONNECTOR)
                        .param("sourceId", SOURCE)
                        .param("resourceId", RESOURCE)
                        .param("versionId", VERSION.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currentGeneration").value(GENERATION.toString()))
                .andExpect(jsonPath("$.generations[0].ontologyReleaseId").value("release-1"))
                .andExpect(jsonPath("$.generations[0].projectReleaseId").value("project-release-1"))
                .andExpect(jsonPath("$.generations[0].projectReleaseDigest").value("sha256:" + "e".repeat(64)))
                .andExpect(jsonPath("$.generations[0].ontologyId").value("it-books"))
                .andExpect(jsonPath("$.generations[0].ontologyBindingSource")
                        .value("EXPLICIT_PROJECT_RELEASE"))
                .andExpect(jsonPath("$.results[0].entities[0].surfaceForm").value("Acme"))
                .andExpect(jsonPath("$.results[0].extractionGeneration").value(GENERATION.toString()))
                .andExpect(jsonPath("$.quarantine[0].reasonCode").value("SCHEMA"));
    }

    @Test
    void promotesKnownGenerationExplicitly() throws Exception {
        when(cache.readSourceVersion(TENANT, CONNECTOR, SOURCE, RESOURCE, VERSION))
                .thenReturn(Optional.of(new SourceVersionRow(TENANT, CONNECTOR, SOURCE, RESOURCE,
                        VERSION, "digest", "rev", Instant.now(), CONTENT, UUID.randomUUID(), "ref")));
        when(quarantine.generations(TENANT, VERSION)).thenReturn(List.of(
                QuarantineGeneration.staged(TENANT, VERSION, GENERATION, "doc", "extraction-v2",
                        "a".repeat(64), null, "model", "rev", Instant.now(), UUID.randomUUID())));
        when(quarantine.promote(eq(TENANT), eq(VERSION), eq(GENERATION), any(), any()))
                .thenReturn(new QuarantineStore.PromotionResult(GENERATION, true));

        mvc.perform(post("/v1/extraction/documents/promote")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"connectorId\":\"upload\",\"sourceId\":\"source-a\","
                                + "\"resourceId\":\"doc.txt\",\"versionId\":\"" + VERSION + "\","
                                + "\"generationId\":\"" + GENERATION + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currentGeneration").value(GENERATION.toString()))
                .andExpect(jsonPath("$.applied").value(true));
    }

    @Test
    void exposesTenantScopedComplianceHardDeleteCascade() throws Exception {
        when(cache.readSourceVersion(TENANT, CONNECTOR, SOURCE, RESOURCE, VERSION))
                .thenReturn(Optional.of(new SourceVersionRow(TENANT, CONNECTOR, SOURCE, RESOURCE,
                        VERSION, "digest", "rev", Instant.now(), CONTENT, UUID.randomUUID(), "ref")));
        List<ComplianceDeletionStore.StepOutcome> steps = List.of(
                new ComplianceDeletionStore.StepOutcome(
                        ComplianceDeletionStore.RecordType.GENERATION_ROWS,
                        ComplianceDeletionStore.StepStatus.COMPLETED, 1, "removed"),
                new ComplianceDeletionStore.StepOutcome(
                        ComplianceDeletionStore.RecordType.DEV_TOUCHED_PROVENANCE,
                        ComplianceDeletionStore.StepStatus.RETAINED_BY_D5_EXCEPTION, 0,
                        "metadata retained"));
        when(complianceDeletion.hardDeleteSource(TENANT, VERSION, CONTENT, "user", "dsar"))
                .thenReturn(new ComplianceDeletionStore.DeletionResult(
                        1, 2, 3, 4, 5, true, true, false, steps));

        mvc.perform(post("/v1/extraction/documents/compliance-delete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"connectorId\":\"upload\",\"sourceId\":\"source-a\","
                                + "\"resourceId\":\"doc.txt\",\"versionId\":\"" + VERSION
                                + "\",\"reason\":\"dsar\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPLIED"))
                .andExpect(jsonPath("$.generations").value(1))
                .andExpect(jsonPath("$.quarantineRecords").value(2))
                .andExpect(jsonPath("$.acceptedCandidates").value(3))
                .andExpect(jsonPath("$.extractionCacheEntries").value(4))
                .andExpect(jsonPath("$.diagnosticArtifacts").value(5))
                .andExpect(jsonPath("$.captureDirectoryRemoved").value(true))
                .andExpect(jsonPath("$.devTouchedRetained").value(true))
                .andExpect(jsonPath("$.steps[0].recordType").value("GENERATION_ROWS"))
                .andExpect(jsonPath("$.steps[1].status").value("RETAINED_BY_D5_EXCEPTION"));
    }

    @Test
    void reportsPartialComplianceDeletionAsRetryableConflict() throws Exception {
        when(cache.readSourceVersion(TENANT, CONNECTOR, SOURCE, RESOURCE, VERSION))
                .thenReturn(Optional.of(new SourceVersionRow(TENANT, CONNECTOR, SOURCE, RESOURCE,
                        VERSION, "digest", "rev", Instant.now(), CONTENT, UUID.randomUUID(), "ref")));
        when(complianceDeletion.hardDeleteSource(TENANT, VERSION, CONTENT, "user", "dsar"))
                .thenThrow(new ComplianceDeletionException("partial", new ComplianceDeletionStore.DeletionResult(
                        1, 0, 0, 0, 0, false, true, false, List.of())));

        mvc.perform(post("/v1/extraction/documents/compliance-delete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"connectorId\":\"upload\",\"sourceId\":\"source-a\","
                                + "\"resourceId\":\"doc.txt\",\"versionId\":\"" + VERSION
                                + "\",\"reason\":\"dsar\"}"))
                .andExpect(status().isConflict());
    }
}

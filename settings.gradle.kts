import org.gradle.kotlin.dsl.maven

rootProject.name = "synanton"

pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven { url = uri("https://maven.aliyun.com/repository/public") }
        maven { url = uri("https://maven.aliyun.com/repository/central") }
        mavenCentral()
    }
}

// Active Java modules - Phase 3 adds control-plane, synanton-mcp, and synflux-router.
// v1.20 adds gpu-contract (synanton.gpu.v1 proto stubs) and gpu-gateway (GPU Execution Plane).
// v1.21 adds extraction-contract (synanton.extraction.v1 proto stubs, mirrored from
// the content_extractor repository) for the Structured Content Extraction Plane.
// v1.24/1.25 adds annotations (AAP-1: annotation definitions, dependency DAG, processing runs).
// v1.27 EWP-1 adds eventing-contract (typed messages only; no publisher or workflow engine).
include(
    "java:shared:common",
    "java:security",
    "java:topology",
    "java:syntology",
    "java:control-plane",
    "java:synanton-mcp",
    "java:ingestion-cache",
    "java:synvault",
    "java:synflux",
    "java:synflux-router",
    "java:synquest",
    "java:relix",
    "java:planner",
    "java:gateway",
    "java:synapt",
    "java:synanton-llm-client",
    "java:gpu-contract",
    "java:gpu-client",
    "java:gpu-gateway",
    "java:extraction-contract",
    "java:extraction-client",
    "java:extraction-engine",
    "java:extraction-compiler",
    "java:annotations",
    "java:content-cache-api",
    "java:eventing-contract",
    "java:eventing-publisher",
    "java:eventing-outbox",
    "java:content-cache-postgres",
    "java:content-cache-grpc",
    "java:storage-contract",
    "java:synvault-api",
    "java:synquest-api",
    "java:storage-testkit",
    "java:synvault-inmemory",
    "java:synquest-inmemory",
    "java:synvault-cassandra",
    "java:storage-provider",
    "java:synvault-ydb",
    "java:synvault-postgres",
    "java:synquest-cassandra",
    "java:synquest-ydb",
    "java:synquest-postgres",
    "java:synquest-milvus",
    "java:synquest-qdrant",
    "java:synquest-lucene",
    "java:synvault-migrate",
    "java:synanton-bench-convergence",
    "java:synanton-bench-corpus",
    "java:synanton-bench-baseline",
    "java:synanton-bench-emitter",
)

// Give each project a flat, predictable path on disk (e.g. java/security)
// instead of the default :java:security style nested layout.
rootProject.children.forEach { renameProjectDir(it) }

fun renameProjectDir(project: ProjectDescriptor) {
    // No-op for now; kept as the place to customise project dirs later.
    project.children.forEach { renameProjectDir(it) }
}

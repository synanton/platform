plugins {
    java
}

allprojects {
    group = "org.synanton"
    version = "0.1.0-SNAPSHOT"
}

subprojects {
    apply(plugin = "java")
    extra["jackson-bom.version"] = "2.18.11"

    extensions.configure<JavaPluginExtension> {
        toolchain {
            languageVersion.set(JavaLanguageVersion.of(21))
        }
    }

    val liveServiceTestProjects = setOf(
        ":java:content-cache-postgres",
        ":java:eventing-outbox",
        ":java:ingestion-cache",
        ":java:relix",
        ":java:synflux",
        ":java:synquest",
        ":java:synquest-cassandra",
        ":java:synquest-lucene",
        ":java:synquest-milvus",
        ":java:synquest-postgres",
        ":java:synquest-qdrant",
        ":java:synquest-ydb",
        ":java:synvault-cassandra",
        ":java:synvault-migrate",
        ":java:synvault-postgres",
        ":java:synvault-ydb",
        ":java:syntology",
        ":java:synanton-bench-emitter",
        ":java:topology",
    )
    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        testLogging {
            events("passed", "skipped", "failed")
        }
        if (project.path in liveServiceTestProjects) {
            // Gradle's build cache must not hide live-service integration coverage.
            outputs.cacheIf("live-service tests always execute") { false }
            outputs.upToDateWhen { false }
        }
    }

    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.compilerArgs.addAll(listOf("-parameters", "-Xlint:all", "-Xlint:-processing"))
    }

    configurations.all {
        resolutionStrategy {
            force(
                "com.fasterxml.jackson.core:jackson-core:2.18.11",
                "com.fasterxml.jackson.core:jackson-databind:2.18.11",
                "com.fasterxml.jackson.core:jackson-annotations:2.18.11",
                "com.fasterxml.jackson.datatype:jackson-datatype-jdk8:2.18.11",
                "com.fasterxml.jackson.datatype:jackson-datatype-jsr310:2.18.11"
            )
        }
    }
}

tasks.register<Exec>("checkBaseImages") {
    group = "verification"
    description = "Fail when a native-dependency runtime image uses Alpine/musl (ADR-024)"
    commandLine("bash", "scripts/ci/check-base-images.sh")
    isIgnoreExitValue = false
}

tasks.register<Exec>("checkNoPlatformDocumentExtraction") {
    group = "verification"
    description = "Fail when platform production sources add document parsers or direct extraction provider dependencies"
    commandLine("bash", "scripts/ci/check-no-platform-document-extraction.sh")
    isIgnoreExitValue = false
}

tasks.register("buildAll") {
    group = "synanton"
    description = "Build every active module"
    dependsOn("checkBaseImages", "checkNoPlatformDocumentExtraction")
    dependsOn(subprojects.map { it.tasks.named("build") })
}

// Fails when the mirrored synanton.extraction.v1 protos diverge from the copy in
// the content_extractor repository. Skips (does not fail) when the peer repo is absent.
tasks.register<Exec>("verifyContractMirror") {
    group = "verification"
    description = "Verify the extraction contract matches the content_extractor repository copy"
    commandLine("./scripts/verify-contract-mirror.sh")
    isIgnoreExitValue = false
}

tasks.register<Exec>("verifyGpuContractMirror") {
    group = "verification"
    description = "Verify the GPU contract matches the gpu-runtime repository copy"
    commandLine("./scripts/verify-gpu-contract-mirror.sh")
    isIgnoreExitValue = false
}

tasks.named("check") {
    dependsOn("checkBaseImages", "checkNoPlatformDocumentExtraction", "verifyContractMirror", "verifyGpuContractMirror")
}

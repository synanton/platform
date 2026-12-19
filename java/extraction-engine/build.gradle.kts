plugins {
    `java-library`
}

// Extraction ports/adapters. Main sources use the JDK only (the CLI hand-writes
// its JSON) so the evaluator can run it without a framework classpath.
dependencies {
    implementation(project(":java:synanton-llm-client"))
    implementation(libs.jackson.databind)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.assertj.core)
    testImplementation(project(":java:extraction-compiler"))
}

tasks.test {
    useJUnitPlatform()
}

plugins {
    id("org.springframework.boot")
    id("io.spring.dependency-management")
    jacoco
}

tasks.named<org.springframework.boot.gradle.tasks.bundling.BootJar>("bootJar") {
    archiveFileName.set("${project.name}.jar")
}

tasks.named<ProcessResources>("processTestResources") {
    from(rootProject.file("docs/api/contract.openapi.yaml"))
}

tasks.test {
    // OwnApiSpecsParseTest reads all specs in docs/api. Without this input, Gradle skips the test when only a spec changes.
    inputs.dir(rootProject.file("docs/api")).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("ownApiSpecs")
    finalizedBy(tasks.jacocoTestReport)
}

tasks.jacocoTestReport {
    dependsOn(tasks.test)
    reports {
        html.required = true
        xml.required = false
        csv.required = false
    }
}

dependencies {
    implementation(project(":shared:common"))
    implementation(project(":shared:web"))
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-restclient")
    implementation("org.apache.httpcomponents.client5:httpclient5")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-data-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-database-postgresql")
    implementation("org.springframework.boot:spring-boot-starter-opentelemetry")
    // alpha dependency, see ADR-0026 — verify log/trace correlation manually on any version bump
    implementation("io.opentelemetry.instrumentation:opentelemetry-logback-appender-1.0:2.20.0-alpha")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-kafka")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("io.swagger.parser.v3:swagger-parser-v3:2.1.48")
    implementation("tools.jackson.dataformat:jackson-dataformat-yaml")
    implementation("io.github.java-diff-utils:java-diff-utils:4.15")
    runtimeOnly("org.postgresql:postgresql")
    testImplementation(project(":shared:test-support"))
    testImplementation(testFixtures(project(":shared:web")))
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("org.springframework.kafka:spring-kafka-test")
    testImplementation("org.springframework.security:spring-security-test")
    testImplementation("org.wiremock:wiremock-standalone:3.9.1")
}

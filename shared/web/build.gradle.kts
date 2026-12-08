plugins {
    id("java-library")
    id("java-test-fixtures")
}

dependencies {
    api(project(":shared:common"))
    api("org.springframework:spring-web")
    api("org.springframework:spring-jdbc")
    api("org.springframework.security:spring-security-core")
    api("io.opentelemetry:opentelemetry-api")
    api("io.github.resilience4j:resilience4j-retry:2.3.0")
    api("org.slf4j:slf4j-api")
    implementation("io.opentelemetry.instrumentation:opentelemetry-jdbc:2.20.0-alpha") // alpha, same version as the logback appender (ADR-0026)
    api("com.nimbusds:nimbus-jose-jwt:10.4") // same version as spring-security-oauth2-jose in the gateway
    compileOnly("org.springframework.boot:spring-boot")
    compileOnly("org.springframework.boot:spring-boot-autoconfigure")
    compileOnly("org.springframework:spring-context")
    compileOnly("io.micrometer:micrometer-observation")
    compileOnly("jakarta.servlet:jakarta.servlet-api")
    // TenantAwareDataSource extends the Hikari pool; each service has Hikari through its JDBC starter.
    compileOnly("com.zaxxer:HikariCP")
    compileOnly("org.springframework.security:spring-security-web")
    // Only KafkaAuditEventAdapter needs it; services that use that adapter bring spring-kafka themselves.
    compileOnly("org.springframework.kafka:spring-kafka")

    testFixturesApi("org.springframework:spring-test")
    testFixturesApi("org.springframework:spring-webmvc")
    testFixturesApi("org.springframework.security:spring-security-web")
    testFixturesApi("io.micrometer:micrometer-tracing-bridge-otel")
    testFixturesApi("io.opentelemetry:opentelemetry-sdk-trace")
    testFixturesApi("io.opentelemetry:opentelemetry-sdk")
    testFixturesCompileOnly("jakarta.servlet:jakarta.servlet-api")
    testFixturesCompileOnly("org.springframework.boot:spring-boot")

    testImplementation("org.springframework.kafka:spring-kafka")
    testImplementation("org.springframework.boot:spring-boot-autoconfigure")
    testImplementation("org.springframework.boot:spring-boot-test")
    testImplementation("jakarta.servlet:jakarta.servlet-api")
    testImplementation("com.zaxxer:HikariCP")
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.mockito:mockito-core")
    testImplementation("org.assertj:assertj-core")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

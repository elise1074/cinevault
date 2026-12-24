plugins {
    id("org.jetbrains.kotlin.plugin.spring")
    id("org.springframework.boot")
    id("io.spring.dependency-management")
}

dependencies {
    implementation(project(":contracts:proto"))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-graphql")
    implementation("org.springframework.boot:spring-boot-starter-grpc-client")
    implementation("org.springframework.boot:spring-boot-starter-data-redis")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.security:spring-security-crypto")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-reactor")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("com.ninja-squad:springmockk:5.0.1")
    testImplementation("io.mockk:mockk:1.14.13")
    testImplementation("com.tngtech.archunit:archunit-junit5:1.5.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test")
}

tasks.named<ProcessResources>("processResources") {
    from(rootProject.file("contracts/graphql/schema.graphqls")) {
        into("graphql")
    }
}

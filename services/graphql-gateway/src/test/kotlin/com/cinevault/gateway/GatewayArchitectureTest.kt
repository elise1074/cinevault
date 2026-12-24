package com.cinevault.gateway

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import org.junit.jupiter.api.Test

class GatewayArchitectureTest {
    private val classes = ClassFileImporter().importPackages("com.cinevault.gateway")

    @Test
    fun `graphql-gateway must remain stateless with zero JPA, JDBC, or SQL dependencies`() {
        noClasses()
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(
                "jakarta.persistence..",
                "org.hibernate..",
                "org.springframework.data.jpa..",
                "org.springframework.jdbc..",
                "java.sql..",
            ).check(classes)
    }

    @Test
    fun `gateway edge controllers must not depend directly on raw gRPC or protobuf types`() {
        noClasses()
            .that()
            .resideInAPackage("com.cinevault.gateway.edge..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(
                "io.grpc..",
                "com.cinevault.proto..",
            ).check(classes)
    }

    @Test
    fun `graphql-gateway must expose GraphQL only and contain no REST controllers`() {
        noClasses()
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("org.springframework.web.bind.annotation..")
            .check(classes)
    }
}

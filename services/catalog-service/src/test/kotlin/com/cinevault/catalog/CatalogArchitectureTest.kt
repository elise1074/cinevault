package com.cinevault.catalog

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import org.junit.jupiter.api.Test

class CatalogArchitectureTest {
    @Test
    fun `catalog-service must not import GraphQL or web REST controllers`() {
        val classes = ClassFileImporter().importPackages("com.cinevault.catalog")
        noClasses()
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(
                "org.springframework.graphql..",
                "graphql..",
                "org.springframework.web.bind.annotation..",
            ).check(classes)
    }
}

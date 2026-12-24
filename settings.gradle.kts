rootProject.name = "cinevault"

include(
    ":contracts:proto",
    ":services:catalog-service",
    ":services:artwork-worker",
    ":services:graphql-gateway",
)

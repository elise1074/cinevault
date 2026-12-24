package com.cinevault.gateway

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class GraphQlGatewayApplication

fun main(args: Array<String>) {
    runApplication<GraphQlGatewayApplication>(*args)
}

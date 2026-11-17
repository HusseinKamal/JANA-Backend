package com.jana

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication

@SpringBootApplication
@ConfigurationPropertiesScan
class JanaApplication

fun main(args: Array<String>) {
    runApplication<JanaApplication>(*args)
}

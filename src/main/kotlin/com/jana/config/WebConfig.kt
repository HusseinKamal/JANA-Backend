package com.jana.config

import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Configuration
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import java.io.File

/**
 * Serves uploaded files from the local filesystem at GET /files/{subfolder}/{filename}.
 *
 * Example:
 *   File saved to  → ./uploads/materials/abc123.pdf
 *   Accessible at  → http://localhost:8080/files/materials/abc123.pdf
 */
@Configuration
@EnableConfigurationProperties(UploadProperties::class)
class WebConfig(private val uploadProps: UploadProperties) : WebMvcConfigurer {

    override fun addResourceHandlers(registry: ResourceHandlerRegistry) {
        // Resolve the upload directory to an absolute path
        val uploadDir = File(uploadProps.dir).let {
            if (it.isAbsolute) it else File(System.getProperty("user.dir"), uploadProps.dir)
        }

        // Create directory if it doesn't exist
        uploadDir.mkdirs()

        // Serve everything under /files/** from the upload directory
        registry.addResourceHandler("/files/**")
            .addResourceLocations("file:${uploadDir.absolutePath}/")
            .setCachePeriod(3600)   // 1-hour browser cache

        // Also keep Spring Boot's default classpath:/static/ handling
        registry.addResourceHandler("/static/**")
            .addResourceLocations("classpath:/static/")
    }
}

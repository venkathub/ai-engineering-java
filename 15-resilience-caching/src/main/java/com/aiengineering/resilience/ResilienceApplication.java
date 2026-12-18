package com.aiengineering.resilience;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.resilience.annotation.EnableResilientMethods;

/** <b>15 - Resilience and Caching</b> entry point (port 8095). Enables retry/concurrency annotations and Spring Cache. */
@SpringBootApplication
@EnableResilientMethods
@EnableCaching
public class ResilienceApplication {
    public static void main(String[] args) {
        SpringApplication.run(ResilienceApplication.class, args);
    }
}

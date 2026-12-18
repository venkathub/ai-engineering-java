package com.aiengineering.prompt_engineering;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * <b>02 - Prompt Engineering</b> - application entry point.
 *
 * <ul>
 *   <li><b>What</b>: the Spring Boot bootstrap class for this module.</li>
 *   <li><b>Why</b>: each module is an independent runnable app so you can study one topic in isolation.</li>
 *   <li><b>When</b>: run it from IntelliJ (green arrow next to main) after reading the module README.</li>
 *   <li><b>Where</b>: listens on http://localhost:8082 (see application.yml).</li>
 *   <li><b>Who</b>: you, the learner; in an enterprise this would be one microservice owned by one team.</li>
 *   <li><b>How</b>: {@code @SpringBootApplication} turns on component scanning and auto-configuration,
 *       which wires Spring AI beans (ChatClient.Builder, EmbeddingModel, VectorStore...) from application.yml.</li>
 * </ul>
 */
@SpringBootApplication
public class PromptEngineeringApplication {
    public static void main(String[] args) {
        SpringApplication.run(PromptEngineeringApplication.class, args);
    }
}

package com.aiengineering.rag_advanced;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * <b>07 - Advanced RAG</b> - application entry point.
 *
 * <ul>
 *   <li><b>What</b>: the Spring Boot bootstrap class for this module.</li>
 *   <li><b>Why</b>: each module is an independent runnable app, so one topic can be studied in isolation.</li>
 *   <li><b>When</b>: after module 06. It starts where that one stopped: plain vector search with a threshold, and the questions it gets wrong.</li>
 *   <li><b>Where</b>: listens on http://localhost:8087 (see application.yml). Needs Postgres with pgvector.</li>
 *   <li><b>How</b>: {@code @SpringBootApplication} turns on component scanning and auto-configuration, which wires the Spring AI
 *       beans (EmbeddingModel, VectorStore, ChatClient.Builder) from application.yml.</li>
 * </ul>
 */
@SpringBootApplication
public class RagAdvancedApplication {
    public static void main(String[] args) {
        SpringApplication.run(RagAdvancedApplication.class, args);
    }
}

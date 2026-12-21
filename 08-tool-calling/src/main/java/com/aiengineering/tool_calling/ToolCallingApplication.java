package com.aiengineering.tool_calling;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * <b>08 - Tool calling</b> - application entry point.
 *
 * <ul>
 *   <li><b>What</b>: the Spring Boot bootstrap class for this module.</li>
 *   <li><b>Why</b>: each module is an independent runnable app, so one topic can be studied in isolation.</li>
 *   <li><b>When</b>: after module 07. Until now the model only wrote text; here it asks the application to look things up and to change things.</li>
 *   <li><b>Where</b>: listens on http://localhost:8088 (see application.yml). Needs no database: the shop is kept in memory.</li>
 *   <li><b>How</b>: {@code @SpringBootApplication} turns on component scanning and auto-configuration, which wires the Spring AI
 *       beans (ChatModel, ChatClient.Builder) from application.yml.</li>
 * </ul>
 */
@SpringBootApplication
public class ToolCallingApplication {
    public static void main(String[] args) {
        SpringApplication.run(ToolCallingApplication.class, args);
    }
}

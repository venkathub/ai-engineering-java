package com.aiengineering.mcp_server;

import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Registers tools with the MCP server.
 *
 * <ul>
 *   <li><b>What</b>: publishes {@link CompanyDirectoryTools} to MCP clients.</li>
 *   <li><b>Why</b>: the starter only exposes tools you register explicitly (deny by default = safer).</li>
 *   <li><b>When</b>: at start-up.</li>
 *   <li><b>Where</b>: configuration layer.</li>
 *   <li><b>Who</b>: server owner.</li>
 *   <li><b>Which</b>: register per-capability groups, not one giant tool bag.</li>
 *   <li><b>How</b>: a {@link ToolCallbackProvider} bean built with {@link MethodToolCallbackProvider}.</li>
 * </ul>
 */
@Configuration
public class McpServerConfig {

    @Bean
    ToolCallbackProvider directoryTools(CompanyDirectoryTools tools) {
        return MethodToolCallbackProvider.builder().toolObjects(tools).build();
    }
}

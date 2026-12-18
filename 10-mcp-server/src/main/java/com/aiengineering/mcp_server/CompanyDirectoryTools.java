package com.aiengineering.mcp_server;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * Tools published through MCP.
 *
 * <ul>
 *   <li><b>What</b>: a tiny "employee directory" capability.</li>
 *   <li><b>Why</b>: realistic example of something many AI apps would reuse.</li>
 *   <li><b>When</b>: invoked by any connected MCP client when the model decides it needs it.</li>
 *   <li><b>Where</b>: discovered via a ToolCallbackProvider bean (see TODO).</li>
 *   <li><b>Who</b>: expose only what callers are authorized to see; do NOT leak PII.</li>
 *   <li><b>Which</b>: read-only first; version your tool names/schemas - clients depend on them.</li>
 *   <li><b>How</b>: same {@code @Tool} annotation as module 08, registered as MethodToolCallbackProvider.</li>
 * </ul>
 */
@Component
public class CompanyDirectoryTools {
    private static final Logger log = LoggerFactory.getLogger(CompanyDirectoryTools.class);


    @Tool(description = "Find the department of an employee by full name.")
    public String findDepartment(@ToolParam(description = "Employee full name") String name) {
        log.debug("MCP tool executed on the SERVER: findDepartment(name={}) - called by a remote MCP client", name);
        // TODO(learner): replace the stub with a real lookup; add authorization + rate limiting.
        return "Engineering (stub for " + name + ")";
    }

    @Tool(description = "List the departments that exist in the company.")
    public java.util.List<String> listDepartments() {
        log.debug("MCP tool executed on the SERVER: listDepartments()");
        return java.util.List.of("Engineering", "Finance", "Support", "Sales");
    }
}

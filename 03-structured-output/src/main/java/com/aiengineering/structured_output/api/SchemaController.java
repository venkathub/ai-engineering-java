package com.aiengineering.structured_output.api;

import com.aiengineering.structured_output.application.ParseService;
import com.aiengineering.structured_output.application.SchemaService;
import com.aiengineering.structured_output.domain.model.ParseResult;
import com.aiengineering.structured_output.domain.model.SchemaInfo;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** The two FREE endpoints: the schemas Spring AI appends to prompts, and a parse lab for model-like replies. No model call, no cost. */
@RestController
public class SchemaController {
    public record ParseRequest(String text) {}

    private final SchemaService schemas;
    private final ParseService parser;

    public SchemaController(SchemaService schemas, ParseService parser) {
        this.schemas = schemas;
        this.parser = parser;
    }

    @GetMapping("/schemas")
    public List<SchemaInfo> schemas() {
        return schemas.all();
    }

    @PostMapping("/parse")
    public ParseResult parse(@RequestBody ParseRequest r) {
        return parser.parse(r.text());
    }
}

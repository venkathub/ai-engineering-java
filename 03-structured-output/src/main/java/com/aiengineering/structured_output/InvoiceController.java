package com.aiengineering.structured_output;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/** POST /extract {text} -> {invoice, violations}. Try messy text, then text with no invoice at all. */
@RestController
public class InvoiceController {

    public record ExtractRequest(String text) {}
    public record ExtractResponse(InvoiceData invoice, List<String> violations) {}

    private final InvoiceExtractor extractor;
    private final OutputValidator validator;

    public InvoiceController(InvoiceExtractor extractor, OutputValidator validator) {
        this.extractor = extractor;
        this.validator = validator;
    }

    @PostMapping("/extract")
    public ExtractResponse extract(@RequestBody ExtractRequest r) {
        InvoiceData data = extractor.extract(r.text());
        return new ExtractResponse(data, validator.validate(data));
    }
}

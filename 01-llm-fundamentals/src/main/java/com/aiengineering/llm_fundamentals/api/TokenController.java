package com.aiengineering.llm_fundamentals.api;

import com.aiengineering.llm_fundamentals.application.TokenService;
import com.aiengineering.llm_fundamentals.domain.model.TokenCount;
import com.aiengineering.llm_fundamentals.domain.model.UsageReport;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Tokens: {@code GET /lab/usage?q=} (real run) and {@code POST /lab/count} (free count). */
@RestController
public class TokenController {
    /** Body of {@code POST /lab/count}. Either field may be omitted. */
    public record CountRequest(String system, String text) {}

    private final TokenService tokens;

    public TokenController(TokenService tokens) {
        this.tokens = tokens;
    }

    @GetMapping("/lab/usage")
    public UsageReport usage(@RequestParam String q) {
        return tokens.usage(q);
    }

    @PostMapping("/lab/count")
    public TokenCount count(@RequestBody CountRequest body) {
        return tokens.count(body.system(), body.text());
    }
}

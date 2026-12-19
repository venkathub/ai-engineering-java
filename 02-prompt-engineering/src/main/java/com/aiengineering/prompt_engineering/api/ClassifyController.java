package com.aiengineering.prompt_engineering.api;

import com.aiengineering.prompt_engineering.application.ClassifyService;
import com.aiengineering.prompt_engineering.domain.model.ClassifyResult;
import com.aiengineering.prompt_engineering.domain.model.Example;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Zero-shot vs few-shot: {@code POST /classify} (costs tokens) and {@code GET /classify/examples} (free). */
@RestController
public class ClassifyController {

    /** {@code fewShot} is optional: leave it out for zero-shot. (A primitive boolean here would make a missing field a 400.) */
    public record ClassifyRequest(String ticket, Boolean fewShot) {}

    private final ClassifyService classify;

    public ClassifyController(ClassifyService classify) {
        this.classify = classify;
    }

    @PostMapping("/classify")
    public ClassifyResult classify(@RequestBody ClassifyRequest r) {
        return classify.classify(r.ticket(), Boolean.TRUE.equals(r.fewShot()));
    }

    /** The examples few-shot mode replays, so you can see exactly what the model is shown. */
    @GetMapping("/classify/examples")
    public List<Example> examples() {
        return classify.examples();
    }
}

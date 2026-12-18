package com.aiengineering.tool_calling;

import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** POST /ask {q}; GET /approvals; POST /approvals/{id}/approve (the human step the model can never trigger). */
@RestController
public class ToolController {

    public record AskRequest(String q) {}

    private final ToolChatService chat;
    private final ApprovalQueue approvals;

    public ToolController(ToolChatService chat, ApprovalQueue approvals) {
        this.chat = chat;
        this.approvals = approvals;
    }

    @PostMapping("/ask")
    public Map<String, String> ask(@RequestBody AskRequest r) { return Map.of("answer", chat.ask(r.q())); }

    @GetMapping("/approvals")
    public List<ApprovalQueue.Pending> approvals() { return approvals.all(); }

    @PostMapping("/approvals/{id}/approve")
    public ApprovalQueue.Pending approve(@PathVariable int id) { return approvals.approve(id); }
}

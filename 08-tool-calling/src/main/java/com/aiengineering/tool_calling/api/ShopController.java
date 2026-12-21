package com.aiengineering.tool_calling.api;

import com.aiengineering.tool_calling.application.ToolService;
import com.aiengineering.tool_calling.domain.model.Approval;
import com.aiengineering.tool_calling.domain.model.AuditEntry;
import com.aiengineering.tool_calling.domain.model.ShopView;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * What the tools act on, and what a person decides.
 * <pre>
 *   GET  /shop?customer=            the customer's orders and the catalogue
 *   POST /shop/reset                the sample data again; empties approvals and audit
 *   GET  /approvals?customer=       writes waiting for a person (all customers without the parameter)
 *   POST /approvals/{id}/approve    runs the stored call, once
 *   POST /approvals/{id}/reject     drops it
 *   GET  /audit                     every tool request and what happened to it, newest first
 * </pre>
 * None of these calls a model. <b>Approving is an HTTP call, not a tool</b>: the model has no way to reach it. In this lab anyone
 * who may call the app may approve; a real service asks for a signed-in member of staff.
 */
@RestController
public class ShopController {
    private final ToolService service;

    public ShopController(ToolService service) {
        this.service = service;
    }

    @GetMapping("/shop")
    public ShopView shop(@RequestParam String customer) {
        return service.shop(customer);
    }

    @PostMapping("/shop/reset")
    public ShopView reset(@RequestParam(required = false) String customer) {
        return service.reset(customer);
    }

    @GetMapping("/approvals")
    public List<Approval> approvals(@RequestParam(required = false) String customer) {
        return service.approvals(customer);
    }

    @PostMapping("/approvals/{id}/approve")
    public Approval approve(@PathVariable String id) {
        return service.approve(id);
    }

    @PostMapping("/approvals/{id}/reject")
    public Approval reject(@PathVariable String id) {
        return service.reject(id);
    }

    @GetMapping("/audit")
    public List<AuditEntry> audit() {
        return service.audit();
    }
}

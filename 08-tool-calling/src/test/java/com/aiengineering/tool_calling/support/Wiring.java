package com.aiengineering.tool_calling.support;

import com.aiengineering.tool_calling.application.ApprovalQueue;
import com.aiengineering.tool_calling.application.ArgumentCheck;
import com.aiengineering.tool_calling.application.AuditTrail;
import com.aiengineering.tool_calling.application.DescriptionExperiment;
import com.aiengineering.tool_calling.application.Gatekeeper;
import com.aiengineering.tool_calling.application.ModelTurn;
import com.aiengineering.tool_calling.application.ShopTools;
import com.aiengineering.tool_calling.application.ToolDefaults;
import com.aiengineering.tool_calling.application.ToolLoop;
import com.aiengineering.tool_calling.application.ToolPolicy;
import com.aiengineering.tool_calling.application.ToolRunner;
import com.aiengineering.tool_calling.application.ToolService;
import com.aiengineering.tool_calling.domain.model.Order;
import com.aiengineering.tool_calling.domain.port.Carrier;
import com.aiengineering.tool_calling.infrastructure.shop.DemoCarrier;
import com.aiengineering.tool_calling.infrastructure.shop.InMemoryShop;
import java.math.BigDecimal;

/**
 * The whole module wired by hand, as Spring would, with a scripted model, a clock the test moves and the real in-memory shop.
 * Limits are small so a test reaches them quickly: 3 rounds, 4 tool calls, a 300 ms tool time limit, 3 pending approvals.
 */
public class Wiring {
    public final ScriptedModel model = new ScriptedModel();
    public final InMemoryShop shop = new InMemoryShop();
    public final MovableClock clock = new MovableClock();
    public final FakeFramework framework = new FakeFramework();
    /** Replace to make the carrier slow or broken. */
    public Carrier carrier = new DemoCarrier();
    public final ToolDefaults defaults = new ToolDefaults(3, 4, 300, 600, new BigDecimal("20"), new BigDecimal("200"), 15, 3, 3, 20);
    public final ShopTools tools = new ShopTools(shop, (country, kg) -> carrier.quote(country, kg), defaults);
    public final ToolRunner runner = new ToolRunner(tools);
    public final ArgumentCheck check = new ArgumentCheck();
    public final ToolPolicy policy = new ToolPolicy(shop, defaults);
    public final AuditTrail audit = new AuditTrail(20, clock);
    public final ApprovalQueue approvals = new ApprovalQueue(15, 3, 3, clock);
    public final Gatekeeper gate = new Gatekeeper(check, policy, runner, approvals, audit);
    public final ModelTurn turn = new ModelTurn(model);
    public final ToolLoop loop = new ToolLoop(turn, gate, defaults);
    public final DescriptionExperiment experiment = new DescriptionExperiment(turn);
    public final ToolService service = new ToolService(loop, gate, approvals, audit, experiment, framework, shop, turn, defaults);

    public Order order(String id) {
        return shop.order(id).orElseThrow();
    }
}

package org.sjtu.se.bookstore.controller;

import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import org.sjtu.se.bookstore.cache.BookDetailCache;
import org.sjtu.se.bookstore.governance.BookDetailGovernance;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.Map;

@RestController
public class GovernanceController {
    private final BookDetailCache cache;
    public GovernanceController(BookDetailCache cache) { this.cache = cache; }
    @GetMapping("/api/admin/governance")
    public Map<String, Object> status() {
        return Map.of("resource", BookDetailGovernance.RESOURCE, "scope", "per-backend-instance",
            "rules", FlowRuleManager.getRules(), "cache", cache.stats());
    }
}

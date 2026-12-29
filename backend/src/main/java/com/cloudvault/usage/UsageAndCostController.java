package com.cloudvault.usage;

import com.cloudvault.security.SecurityContextHelper;
import com.cloudvault.usage.UsageQueryService.ConnectionUsageSummary;
import com.cloudvault.usage.UsageQueryService.CostProtectionStatusDto;
import com.cloudvault.usage.UsageQueryService.UsageBudgetDto;
import com.cloudvault.usage.UsageQueryService.UsageEventDto;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class UsageAndCostController {

    private final UsageQueryService usageQueryService;
    private final SecurityContextHelper security;

    public UsageAndCostController(UsageQueryService usageQueryService, SecurityContextHelper security) {
        this.usageQueryService = usageQueryService;
        this.security = security;
    }

    @GetMapping("/usage")
    public List<ConnectionUsageSummary> getAllUsage() {
        return usageQueryService.getAllUsage(security.requireCurrentUser().userId());
    }

    @GetMapping("/usage/{connectionId}")
    public ConnectionUsageSummary getConnectionUsage(@PathVariable UUID connectionId) {
        return usageQueryService.getConnectionUsage(security.requireCurrentUser().userId(), connectionId);
    }

    @GetMapping("/usage/{connectionId}/events")
    public List<UsageEventDto> getConnectionEvents(@PathVariable UUID connectionId,
                                                   @RequestParam(defaultValue = "50") int limit) {
        return usageQueryService.getEvents(security.requireCurrentUser().userId(), connectionId, limit);
    }

    @GetMapping("/usage/{connectionId}/budget")
    public List<UsageBudgetDto> getConnectionBudgets(@PathVariable UUID connectionId) {
        return usageQueryService.getConnectionUsage(security.requireCurrentUser().userId(), connectionId).budgets();
    }

    @GetMapping("/cost-protection/status")
    public CostProtectionStatusDto getCostProtectionStatus() {
        return usageQueryService.getGlobalStatus(security.requireCurrentUser().userId());
    }

    @GetMapping("/cost-protection/budgets")
    public List<UsageBudgetDto> getCostProtectionBudgets() {
        return usageQueryService.getAllBudgets(security.requireCurrentUser().userId());
    }

    @GetMapping("/cost-protection/events")
    public List<UsageEventDto> getCostProtectionEvents(@RequestParam(defaultValue = "100") int limit) {
        return usageQueryService.getEvents(security.requireCurrentUser().userId(), null, limit);
    }
}

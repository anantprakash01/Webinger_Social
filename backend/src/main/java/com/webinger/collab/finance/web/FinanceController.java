package com.webinger.collab.finance.web;

import com.webinger.collab.finance.service.FinanceService;
import com.webinger.collab.finance.service.FinanceService.Overview;
import com.webinger.collab.payout.service.PayoutService;
import com.webinger.collab.payout.service.PayoutService.PayoutDto;
import com.webinger.collab.security.AuthUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Admin finance (v3.4): the dashboard and retrying a failed payout. Admins only. */
@RestController
public class FinanceController {
    private final FinanceService finance;
    private final PayoutService payouts;

    public FinanceController(FinanceService finance, PayoutService payouts) {
        this.finance = finance;
        this.payouts = payouts;
    }

    @GetMapping("/admin/finance")
    public Overview overview(@AuthenticationPrincipal AuthUser me, @RequestParam(required = false) String days) {
        return finance.overview(me, days);
    }

    @PostMapping("/admin/payouts/{id}/retry")
    public PayoutDto retry(@AuthenticationPrincipal AuthUser me, @RequestHeader(name = "Idempotency-Key", required = false) String key, @PathVariable String id) {
        return payouts.retryOnce(me, key, id);
    }
}

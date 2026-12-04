package com.webinger.collab.plan.web;

import com.webinger.collab.plan.service.PlanService;
import com.webinger.collab.plan.service.PlanService.SubscriptionRequest;
import com.webinger.collab.plan.service.PlanService.SubscriptionView;
import com.webinger.collab.security.AuthUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The brand's plan (FR-66, v3.2). The plan catalogue itself is public at GET /fees. */
@RestController
@RequestMapping("/brands/me/subscription")
public class PlanController {
    private final PlanService plans;

    public PlanController(PlanService plans) {
        this.plans = plans;
    }

    @GetMapping
    public SubscriptionView mine(@AuthenticationPrincipal AuthUser me) {
        return plans.mine(me);
    }

    @PostMapping
    public SubscriptionView change(@AuthenticationPrincipal AuthUser me, @RequestHeader(name = "Idempotency-Key", required = false) String key,
            @RequestBody(required = false) SubscriptionRequest body) {
        return plans.change(me, key, body);
    }

    @PostMapping("/cancel")
    public SubscriptionView cancel(@AuthenticationPrincipal AuthUser me) {
        return plans.cancel(me);
    }

    @PostMapping("/resume")
    public SubscriptionView resume(@AuthenticationPrincipal AuthUser me) {
        return plans.resume(me);
    }
}

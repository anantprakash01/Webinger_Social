package com.webinger.collab.promo.web;

import com.webinger.collab.promo.service.PromoService;
import com.webinger.collab.promo.service.PromoService.PromoDto;
import com.webinger.collab.promo.service.PromoService.PromoInput;
import com.webinger.collab.promo.service.PromoService.PromoList;
import com.webinger.collab.promo.service.PromoService.ReferralInvite;
import com.webinger.collab.promo.service.PromoService.ReferralOverview;
import com.webinger.collab.security.AuthUser;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Promo codes (admin) and referrals (v3.3). Codes are applied at checkout through GET /orders/quote and POST /orders. */
@RestController
public class PromoController {
    private final PromoService promos;

    public PromoController(PromoService promos) {
        this.promos = promos;
    }

    /** Public: who invited you, for the sign-up banner. */
    @GetMapping("/referrals/{code}")
    public ReferralInvite invite(@PathVariable String code) {
        return promos.invite(code);
    }

    @GetMapping("/me/referrals")
    public ReferralOverview mine(@AuthenticationPrincipal AuthUser me) {
        return promos.mine(me);
    }

    @GetMapping("/admin/promo-codes")
    public PromoList list(@AuthenticationPrincipal AuthUser me) {
        return promos.list(me);
    }

    @PostMapping("/admin/promo-codes")
    @ResponseStatus(HttpStatus.CREATED)
    public PromoDto create(@AuthenticationPrincipal AuthUser me, @RequestBody(required = false) PromoInput body) {
        return promos.create(me, body);
    }

    @PatchMapping("/admin/promo-codes/{id}")
    public PromoDto setActive(@AuthenticationPrincipal AuthUser me, @PathVariable String id, @RequestBody(required = false) Map<String, Object> body) {
        return promos.setActive(me, id, body);
    }
}

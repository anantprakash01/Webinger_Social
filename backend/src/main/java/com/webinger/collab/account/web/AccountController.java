package com.webinger.collab.account.web;

import com.webinger.collab.account.service.AccountService;
import com.webinger.collab.account.service.AccountService.DeletionRequest;
import com.webinger.collab.account.service.AccountService.SignedOut;
import com.webinger.collab.common.web.Rules;
import com.webinger.collab.common.web.Rules.ValidEmail;
import com.webinger.collab.common.web.Rules.ValidPassword;
import com.webinger.collab.security.AuthUser;
import com.webinger.collab.user.web.MeDto;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Account settings (v2.2): password, email, other devices, data export, deletion with a 30-day grace period (FR-06). */
@RestController
@RequestMapping("/me")
public class AccountController {
    private final AccountService accounts;

    public AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    public record ChangePassword(String currentPassword, @ValidPassword String newPassword) {}

    public record ChangeEmail(@ValidEmail String newEmail, String currentPassword) {
        public ChangeEmail {
            newEmail = Rules.email(newEmail);
        }
    }

    @PostMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@AuthenticationPrincipal AuthUser me, @Valid @RequestBody ChangePassword body) {
        accounts.changePassword(me, body.currentPassword(), body.newPassword());
    }

    @PostMapping("/email")
    public MeDto changeEmail(@AuthenticationPrincipal AuthUser me, @Valid @RequestBody ChangeEmail body) {
        return accounts.changeEmail(me, body.newEmail(), body.currentPassword());
    }

    @PostMapping("/sessions/revoke-others")
    public SignedOut signOutOthers(@AuthenticationPrincipal AuthUser me) {
        return accounts.signOutOthers(me);
    }

    @GetMapping("/export")
    public Map<String, Object> export(@AuthenticationPrincipal AuthUser me) {
        return accounts.export(me);
    }

    @PostMapping("/deletion")
    public MeDto requestDeletion(@AuthenticationPrincipal AuthUser me, @RequestBody(required = false) DeletionRequest body) {
        return accounts.requestDeletion(me, body);
    }

    @DeleteMapping("/deletion")
    public MeDto cancelDeletion(@AuthenticationPrincipal AuthUser me) {
        return accounts.cancelDeletion(me);
    }
}

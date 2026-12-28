package fr.alex_app.api.llm.credits;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.security.AuthUser;
import fr.alex_app.api.security.otp.SensitiveAdminAction;

/** The wallet (CONCEPTION-model-router.md §20.3, §20.5, §20.6, §21). */
@RestController
class CreditController {

    private final CreditService credits;

    CreditController(CreditService credits) {
        this.credits = credits;
    }

    @GetMapping("/account/llm/wallet")
    Map<String, Object> wallet(@AuthenticationPrincipal AuthUser user, @RequestParam(required = false) Long cursor) {
        return credits.view(user.id(), cursor);
    }

    @GetMapping("/admin/users/{userId}/llm-wallet")
    Map<String, Object> userWallet(@PathVariable UUID userId, @RequestParam(required = false) Long cursor) {
        return credits.view(userId, cursor);
    }

    @PostMapping("/admin/users/{userId}/llm-credits")
    @ResponseStatus(HttpStatus.CREATED)
    @SensitiveAdminAction("give AI credits")
    Map<String, Object> grant(@AuthenticationPrincipal AuthUser admin, @PathVariable UUID userId,
            @RequestBody CreditService.GrantRequest body) {
        return credits.grant(admin.id(), userId, body);
    }

    @PostMapping("/admin/users/{userId}/llm-credits/adjust")
    @SensitiveAdminAction("adjust an AI credits wallet")
    Map<String, Object> adjust(@AuthenticationPrincipal AuthUser admin, @PathVariable UUID userId,
            @RequestBody CreditService.AdjustRequest body) {
        return credits.adjust(admin.id(), userId, body);
    }

    @GetMapping("/admin/llm/credits/liability")
    Map<String, Object> liability(@RequestParam(required = false) String month) {
        return credits.liability(month);
    }

    @GetMapping("/admin/llm/credits/check")
    List<Map<String, Object>> check() {
        return credits.check();
    }
}

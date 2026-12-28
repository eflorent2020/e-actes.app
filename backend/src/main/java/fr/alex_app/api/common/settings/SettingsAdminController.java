package fr.alex_app.api.common.settings;

import java.util.List;
import java.util.Map;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.api.security.AuthUser;

/** Runtime settings (app_setting): value, default, bounds; a PATCH applies at once. */
@RestController
@RequestMapping("/admin/settings")
class SettingsAdminController {

    private final AppSettings settings;

    SettingsAdminController(AppSettings settings) {
        this.settings = settings;
    }

    @GetMapping
    List<AppSettings.View> list() {
        return settings.list();
    }

    @PatchMapping
    List<AppSettings.View> update(@AuthenticationPrincipal AuthUser user, @RequestBody Map<String, Object> changes) {
        return settings.update(user.id(), changes);
    }
}

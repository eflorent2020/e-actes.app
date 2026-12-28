package fr.alex_app.api.backup;

import java.time.Duration;
import java.util.List;

import org.springframework.stereotype.Component;

import fr.alex_app.api.common.settings.SettingDefinition;
import fr.alex_app.api.common.settings.SettingDefinitions;

/** How long backups are kept after the end of a subscription (CONCEPTION-facturation.md §F19). */
@Component
class BackupRetentionSettings implements SettingDefinitions {

    static final String RETENTION = "backup.retention-after-end";

    @Override
    public List<SettingDefinition> definitions() {
        return List.of(SettingDefinition.duration(RETENTION, Duration.ofDays(30), Duration.ofDays(7), Duration.ofDays(365),
                "Backups kept after the end of a subscription, before they are erased."));
    }
}

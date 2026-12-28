package fr.alex_app.api.billing;

import static fr.alex_app.api.common.settings.SettingDefinition.duration;
import static fr.alex_app.api.common.settings.SettingDefinition.integer;

import java.time.Duration;
import java.util.List;

import org.springframework.stereotype.Component;

import fr.alex_app.api.common.settings.SettingDefinition;
import fr.alex_app.api.common.settings.SettingDefinitions;

/** The billing's runtime settings (CONCEPTION-facturation.md §F13), in app_setting. */
@Component
public class BillingSettings implements SettingDefinitions {

    public static final String MAX_PENDING = "billing.checkout.max-pending";
    public static final String CHECKOUT_EXPIRY = "billing.checkout.expiry";
    public static final String GRACE = "billing.subscription.grace-period";
    public static final String TRIAL_REMINDER_DAYS = "billing.trial.reminder-days";
    public static final String PAYLOAD_RETENTION = "billing.event-payload-retention";
    /** 1: the live channel sells; 0: closed to the clients (the testers, webhooks and catalogue go on). */
    public static final String PAYMENTS_OPEN = "billing.payments.open";

    @Override
    public List<SettingDefinition> definitions() {
        return List.of(
                integer(MAX_PENDING, 5, 1, 20, "Orders waiting for payment per account."),
                duration(CHECKOUT_EXPIRY, Duration.ofHours(24), Duration.ofHours(1), Duration.ofHours(72),
                        "Lifetime of a payment page."),
                duration(GRACE, Duration.ofDays(14), Duration.ZERO, Duration.ofDays(30),
                        "Rights kept after a failed renewal (covers the provider's retries)."),
                integer(TRIAL_REMINDER_DAYS, 7, 1, 30, "Days before the end of a trial when the customer is reminded."),
                duration(PAYLOAD_RETENTION, Duration.ofDays(395), Duration.ofDays(183), Duration.ofDays(3660),
                        "Payment events keep their payload (personal data) this long."),
                integer(PAYMENTS_OPEN, 1, 0, 1,
                        "1: the clients may pay (live channel); 0: closed to them, billing testers excepted."));
    }
}

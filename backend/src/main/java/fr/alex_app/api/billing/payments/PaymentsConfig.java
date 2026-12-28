package fr.alex_app.api.billing.payments;

import java.time.Clock;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import fr.alex_app.api.billing.BillingProperties;
import fr.alex_app.api.billing.BillingSettings;
import fr.alex_app.api.common.settings.AppSettings;
import fr.alex_app.api.billing.payments.stripe.StripeProvider;
import fr.alex_app.api.config.AlexProperties;
import tools.jackson.databind.json.JsonMapper;

/**
 * The payment channels (§F8, MODOP-Stripe.md): the live one (`alex.billing.provider`) and the test one
 * (`alex.billing.test.provider`), each `fake`, `stripe` or `disabled`; both can run at once.
 */
@Configuration
@EnableConfigurationProperties(BillingProperties.class)
class PaymentsConfig {

    @Bean
    Payments payments(BillingProperties properties, ObjectProvider<PaymentEventProcessor> processor, JsonMapper json,
            Clock clock, AlexProperties alex, AppSettings settings) {
        String api = alex.publicUrl().toString().replaceAll("/+$", "") + "/api";
        return new Payments(build(properties, properties.liveChannel(), processor, json, clock, api),
                build(properties, properties.testChannel(), processor, json, clock, api),
                () -> settings.number(BillingSettings.PAYMENTS_OPEN) == 1);
    }

    static PaymentProvider build(BillingProperties properties, BillingProperties.Channel channel,
            ObjectProvider<PaymentEventProcessor> processor, JsonMapper json, Clock clock, String api) {
        if (!channel.enabled()) {
            return null;
        }
        return switch (channel.provider().strip().toLowerCase(java.util.Locale.ROOT)) {
            case "fake" -> {
                // a payment page that pays without money: development and tests only
                if (!properties.fakeAllowed()) {
                    throw new IllegalStateException("the fake payment provider needs ALEX_PAYMENT_FAKE_ALLOWED=true"
                            + " (development, tests); never in production");
                }
                yield new FakeProvider(channel, processor, json, clock, api);
            }
            case "stripe" -> new StripeProvider(properties, channel, json, clock);
            default -> throw new IllegalStateException("unknown payment provider " + channel.provider());
        };
    }
}

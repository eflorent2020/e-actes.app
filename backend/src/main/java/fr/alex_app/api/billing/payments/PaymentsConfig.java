package fr.alex_app.api.billing.payments;

import java.time.Clock;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import fr.alex_app.api.billing.BillingProperties;
import fr.alex_app.api.config.AlexProperties;
import tools.jackson.databind.json.JsonMapper;

/** The payment provider of `alex.billing.provider` (§F8): `fake` here, `stripe` in lot 8, none when `disabled`. */
@Configuration
@EnableConfigurationProperties(BillingProperties.class)
class PaymentsConfig {

    @Bean
    @ConditionalOnProperty(name = "alex.billing.provider", havingValue = "fake")
    FakeProvider fakePaymentProvider(BillingProperties properties, ObjectProvider<PaymentEventProcessor> processor,
            JsonMapper json, Clock clock, AlexProperties alex) {
        String api = alex.publicUrl().toString().replaceAll("/+$", "") + "/api";
        return new FakeProvider(properties, processor, json, clock, api);
    }

    @Bean
    @ConditionalOnProperty(name = "alex.billing.provider", havingValue = "stripe")
    fr.alex_app.api.billing.payments.stripe.StripeProvider stripePaymentProvider(BillingProperties properties,
            JsonMapper json, Clock clock) {
        return new fr.alex_app.api.billing.payments.stripe.StripeProvider(properties, json, clock);
    }
}

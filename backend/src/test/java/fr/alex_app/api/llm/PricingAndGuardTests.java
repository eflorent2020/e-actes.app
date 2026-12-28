package fr.alex_app.api.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.net.InetAddress;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import fr.alex_app.api.common.ApiException;
import fr.alex_app.api.common.settings.SettingDefinition;
import fr.alex_app.api.llm.config.UpstreamUrlGuard;
import fr.alex_app.api.llm.pricing.Pricing;
import fr.alex_app.api.llm.pricing.Pricing.Rates;
import fr.alex_app.api.llm.pricing.Pricing.Tokens;

class PricingAndGuardTests {

    /** 2 € / 0.5 € / 6 € per Mtok in EUR, ×1.30. */
    private static final Rates EUR = new Rates(2_000_000, 500_000, 6_000_000, 1_000_000, 13_000, 0);

    @Test
    void cachedTokensArePartOfThePromptAndReasoningOfTheCompletion() {
        // 1000 prompt of which 400 cached, 500 completion (reasoning included)
        Pricing.Amount a = Pricing.price(EUR, new Tokens(1_000, 400, 500), 10_000);
        // 600 × 2 + 400 × 0.5 + 500 × 6 = 1200 + 200 + 3000 = 4400 micro-EUR
        assertThat(a.costMicroEur()).isEqualTo(4_400);
        assertThat(a.billedMicroEur()).isEqualTo(5_720);
        // a plan factor of ×0.90
        assertThat(Pricing.price(EUR, new Tokens(1_000, 400, 500), 9_000).billedMicroEur()).isEqualTo(5_148);
    }

    @Test
    void exchangeRateMinimumChargeAndOneRoundingUp() {
        Rates usd = new Rates(3_000_000, 0, 15_000_000, 920_000, 13_000, 0);
        // 1 token in, 1 out: (3 + 15) micro-USD × 0.92 = 16.56 micro-EUR → 17; ×1.3 = 21.528 → 22
        Pricing.Amount a = Pricing.price(usd, new Tokens(1, 0, 1), 10_000);
        assertThat(a.costMicroEur()).isEqualTo(17);
        assertThat(a.billedMicroEur()).isEqualTo(22);
        Rates floor = new Rates(3_000_000, 0, 15_000_000, 920_000, 13_000, 1_000);
        assertThat(Pricing.price(floor, new Tokens(1, 0, 1), 10_000).billedMicroEur()).isEqualTo(1_000);
        assertThat(Pricing.price(floor, new Tokens(0, 0, 0), 10_000).billedMicroEur()).isZero();
        assertThat(Pricing.price(EUR, new Tokens(10, 50, 0), 10_000).costMicroEur()).isEqualTo(5); // cached capped
    }

    @Test
    void customerPricesAndLossCheck() {
        assertThat(Pricing.customerEurPerMtok(2_000_000, 1_000_000, 13_000, 10_000)).isEqualByComparingTo("2.6");
        assertThat(Pricing.customerEurPerMtok(3_000_000, 920_000, 13_000, 10_000)).isEqualByComparingTo(new BigDecimal("3.588"));
        assertThat(Pricing.sellsAtLoss(13_000, 7_000)).isTrue();
        assertThat(Pricing.sellsAtLoss(13_000, 8_000)).isFalse();
    }

    @Test
    void theGuardOnlyAllowsHttpsToPublicAddresses() throws Exception {
        UpstreamUrlGuard strict = new UpstreamUrlGuard(new LlmProperties(false, null, "1", LlmProperties.UpstreamGuard.STRICT));
        for (String bad : List.of("http://api.mistral.ai/v1", "https://127.0.0.1/v1", "https://10.0.0.5/v1",
                "https://169.254.169.254/latest", "https://[::1]/v1", "https://api.example.com/v1?x=1",
                "https://user@host/v1", "ftp://x")) {
            assertThatThrownBy(() -> strict.check(bad)).as(bad).isInstanceOf(ApiException.class);
        }
        strict.check("https://1.1.1.1/v1");
        new UpstreamUrlGuard(new LlmProperties(false, null, "1", LlmProperties.UpstreamGuard.OFF)).check("http://127.0.0.1:1/v1");
        for (String addr : List.of("100.64.0.1", "192.168.1.1", "172.16.0.1", "0.0.0.0", "fd00::1", "fe80::1", "224.0.0.1")) {
            assertThat(isPublic(addr)).as(addr).isFalse();
        }
        assertThat(isPublic("8.8.8.8")).isTrue();
        assertThat(isPublic("2a00:1450::1")).isTrue();
    }

    @Test
    void settingsAreTypedAndBounded() throws Exception {
        SettingDefinition d = SettingDefinition.duration("x", Duration.ofMinutes(10), Duration.ofMinutes(1),
                Duration.ofMinutes(30), "");
        var parse = SettingDefinition.class.getDeclaredMethod("parse", Object.class);
        parse.setAccessible(true);
        assertThat(parse.invoke(d, "PT5M")).isEqualTo(Duration.ofMinutes(5));
        assertThatThrownBy(() -> parse.invoke(d, "PT31M")).hasCauseInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> parse.invoke(d, 5)).hasCauseInstanceOf(IllegalArgumentException.class);
        SettingDefinition n = SettingDefinition.integer("y", 3, 1, 5, "");
        assertThat(parse.invoke(n, 4)).isEqualTo(4L);
        assertThatThrownBy(() -> parse.invoke(n, 4.5)).hasCauseInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> parse.invoke(n, 9)).hasCauseInstanceOf(IllegalArgumentException.class);
        assertThat(Map.of()).isEmpty();
    }

    private static boolean isPublic(String address) throws Exception {
        var m = UpstreamUrlGuard.class.getDeclaredMethod("isPublic", InetAddress.class);
        m.setAccessible(true);
        return (boolean) m.invoke(null, InetAddress.getByName(address));
    }
}

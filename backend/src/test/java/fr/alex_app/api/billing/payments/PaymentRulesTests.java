package fr.alex_app.api.billing.payments;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import fr.alex_app.api.billing.checkout.OrderRepository.Status;
import fr.alex_app.api.billing.checkout.OrderStates;
import fr.alex_app.api.billing.payments.PaymentEvent.Kind;

/** §F5, §F8: the order's state machine never goes back; the fake's events translate. */
class PaymentRulesTests {

    @Test
    void anOrderNeverSkipsNorGoesBack() {
        assertThat(OrderStates.next(Status.PENDING_PAYMENT, Kind.PAYMENT_SUCCEEDED, false)).isEqualTo(Status.PAID);
        assertThat(OrderStates.next(Status.PAID, Kind.CHECKOUT_EXPIRED, false)).isNull();
        assertThat(OrderStates.next(Status.PAID, Kind.PAYMENT_FAILED, false)).isNull();
        assertThat(OrderStates.next(Status.EXPIRED, Kind.PAYMENT_SUCCEEDED, false)).isNull();
        assertThat(OrderStates.next(Status.PAID, Kind.REFUNDED, false)).isEqualTo(Status.PARTIALLY_REFUNDED);
        assertThat(OrderStates.next(Status.PARTIALLY_REFUNDED, Kind.REFUNDED, true)).isEqualTo(Status.REFUNDED);
        assertThat(OrderStates.next(Status.REFUNDED, Kind.REFUNDED, true)).isNull();
        assertThat(OrderStates.next(Status.PAID, Kind.DISPUTE_OPENED, false)).isEqualTo(Status.DISPUTED);
        assertThat(OrderStates.next(Status.DISPUTED, Kind.DISPUTE_WON, false)).isEqualTo(Status.PAID);
        assertThat(OrderStates.next(Status.DISPUTED, Kind.DISPUTE_LOST, false)).isEqualTo(Status.REFUNDED);
        assertThat(OrderStates.next(Status.CREATED, Kind.PAYMENT_PROCESSING, false)).isEqualTo(Status.PENDING_PAYMENT);
        assertThat(OrderStates.next(Status.PAID, Kind.RENEWED, false)).isNull();
    }

    @Test
    void theFakesTypesTranslate() {
        assertThat(FakeProvider.kind("payment.succeeded")).isEqualTo(Kind.PAYMENT_SUCCEEDED);
        assertThat(FakeProvider.kind("invoice.paid")).isEqualTo(Kind.RENEWED);
        assertThat(FakeProvider.kind("customer.updated")).isEqualTo(Kind.IGNORED);
        assertThat(FakeProvider.kind("invoice.processing")).isEqualTo(Kind.PAYMENT_PROCESSING);
    }
}

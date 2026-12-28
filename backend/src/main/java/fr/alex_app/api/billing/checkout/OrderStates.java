package fr.alex_app.api.billing.checkout;

import fr.alex_app.api.billing.checkout.OrderRepository.Status;
import fr.alex_app.api.billing.payments.PaymentEvent.Kind;

/**
 * The order's state machine (CONCEPTION-facturation.md §F5): never a state skipped, never a step back; an event
 * that would go back is ignored (and recorded as such). (pure, tested)
 */
public final class OrderStates {

    private OrderStates() {
    }

    /** The state after `event`, or null when the event does not apply in `current`. */
    public static Status next(Status current, Kind event, boolean fullyRefunded) {
        boolean waiting = current == Status.CREATED || current == Status.PENDING_PAYMENT;
        boolean settled = current == Status.PAID || current == Status.PARTIALLY_REFUNDED;
        return switch (event) {
            case CHECKOUT_COMPLETED, PAYMENT_PROCESSING -> waiting ? Status.PENDING_PAYMENT : null;
            case PAYMENT_SUCCEEDED -> waiting ? Status.PAID : null;
            case PAYMENT_FAILED -> waiting ? Status.FAILED : null;
            case CHECKOUT_EXPIRED -> waiting ? Status.EXPIRED : null;
            case REFUNDED -> settled ? (fullyRefunded ? Status.REFUNDED : Status.PARTIALLY_REFUNDED) : null;
            case DISPUTE_OPENED -> settled ? Status.DISPUTED : null;
            case DISPUTE_WON -> current == Status.DISPUTED ? Status.PAID : null;
            case DISPUTE_LOST -> current == Status.DISPUTED ? Status.REFUNDED : null;
            default -> null;
        };
    }
}

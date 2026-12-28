package fr.alex_app.api.billing.payments;

/** What processing an event did: PROCESSED, or IGNORED with why (a step back, a duplicate, a document of theirs). */
public record Outcome(boolean processed, String note) {

    public static final Outcome PROCESSED = new Outcome(true, null);

    public static Outcome ignored(String why) {
        return new Outcome(false, why);
    }

    /** An event about an order or a subscription we do not know: kept FAILED and reported to the admins. */
    public static class UnknownTarget extends RuntimeException {
        public UnknownTarget(String message) {
            super(message);
        }
    }
}

package fr.alex_app.api.mail;

/** Sends one rendered email. Returns the provider's message id; throws on any failure (the outbox retries). */
public interface MailTransport {

    record Mail(String to, String subject, String text, String html) {
    }

    String send(String idempotencyKey, Mail mail) throws Exception;
}

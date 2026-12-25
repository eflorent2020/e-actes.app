package fr.alex_app.api.mail;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.nimbusds.jose.util.JSONObjectUtils;

import fr.alex_app.api.config.EactesProperties;

/**
 * Resend's HTTP API (POST /emails). The Idempotency-Key makes a retry after a lost response harmless: Resend sends
 * the email once per key.
 */
class ResendTransport implements MailTransport {

    private final RestClient http;
    private final String from;

    ResendTransport(EactesProperties.Mail mail) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(15));
        this.http = RestClient.builder()
                .baseUrl(mail.resendUrl().toString())
                .requestFactory(factory)
                .defaultHeader("Authorization", "Bearer " + mail.resendApiKey())
                .build();
        this.from = mail.from();
    }

    @Override
    public String send(String idempotencyKey, Mail mail) throws Exception {
        String body = JSONObjectUtils.toJSONString(Map.of(
                "from", from,
                "to", List.of(mail.to()),
                "subject", mail.subject(),
                "text", mail.text(),
                "html", mail.html()));
        String response = http.post().uri("/emails")
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class);
        Object id = JSONObjectUtils.parse(response == null ? "{}" : response).get("id");
        if (id == null) {
            throw new IllegalStateException("Resend answered without an id");
        }
        return id.toString();
    }
}

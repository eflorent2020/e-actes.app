package fr.alex_app.api.assistance;

import java.nio.file.Path;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Remote assistance (RustDesk, self-hosted): `host` and `key` are those of the RustDesk server (hbbs/hbbr started with
 * `-k _`, key file `id_ed25519.pub`); `clientFile` is the official Windows client, served to signed-in customers
 * under a name that carries the host and the key (RustDesk reads them from its own file name). Without a host or a
 * key, the feature is off.
 */
@ConfigurationProperties("alex.assistance")
public record AssistanceProperties(String host, String key, Path clientFile, String clientVersion, Duration requestTtl) {

    public AssistanceProperties {
        requestTtl = requestTtl == null ? Duration.ofHours(1) : requestTtl;
    }

    public boolean enabled() {
        return host != null && !host.isBlank() && key != null && !key.isBlank();
    }

    /** `rustdesk-host=<host>,key=<key>.exe`: the client configures itself from it (Windows). */
    public String clientFileName() {
        return "rustdesk-host=" + host + ",key=" + key + ".exe";
    }
}

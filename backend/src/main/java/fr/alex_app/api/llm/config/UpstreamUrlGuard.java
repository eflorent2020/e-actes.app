package fr.alex_app.api.llm.config;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import fr.alex_app.api.common.ApiException;
import fr.alex_app.api.llm.LlmProperties;

/**
 * Where the API may send requests on an administrator's say-so (§13, anti-SSRF): an https URL whose host only
 * resolves to public addresses. Checked when a provider is saved and again before each call (DNS can change).
 */
@Component
public class UpstreamUrlGuard {

    private static final Pattern BASE_URL = Pattern.compile("^https://[A-Za-z0-9.-]+(:[0-9]{1,5})?(/[A-Za-z0-9._~/-]*)?$");

    private final boolean strict;

    public UpstreamUrlGuard(LlmProperties properties) {
        this.strict = properties.upstreamGuard() != LlmProperties.UpstreamGuard.OFF;
    }

    /** Throws 400 INVALID_BASE_URL unless the URL may be called. */
    public void check(String baseUrl) {
        if (!strict) {
            return;
        }
        if (baseUrl == null || !BASE_URL.matcher(baseUrl).matches()) {
            throw ApiException.validation("baseUrl", "INVALID_BASE_URL", "An https URL without query or fragment.");
        }
        String host = URI.create(baseUrl).getHost();
        try {
            for (InetAddress address : InetAddress.getAllByName(host)) {
                if (!isPublic(address)) {
                    throw ApiException.validation("baseUrl", "PRIVATE_ADDRESS", "The host resolves to a private address.");
                }
            }
        } catch (UnknownHostException e) {
            throw ApiException.validation("baseUrl", "UNKNOWN_HOST", "The host does not resolve.");
        }
    }

    /** Loopback, private, link-local, CGNAT, unique-local, multicast and unspecified addresses are not public. */
    static boolean isPublic(InetAddress a) {
        if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress() || a.isSiteLocalAddress()
                || a.isMulticastAddress()) {
            return false;
        }
        byte[] b = a.getAddress();
        if (a instanceof Inet4Address) {
            int first = b[0] & 0xff;
            int second = b[1] & 0xff;
            boolean cgnat = first == 100 && second >= 64 && second <= 127;
            return !cgnat && first != 0;
        }
        if (a instanceof Inet6Address) {
            return (b[0] & 0xfe) != 0xfc; // fc00::/7
        }
        return true;
    }
}

package fr.alex_app.api;

import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET /api/ : a small banner (service name + version), used by the smoke test and the e2e workflow.
 * Every endpoint lives under /api (server.servlet.context-path). The edge Caddy routes
 * api.alex-app.fr/x to /api/x, and www.alex-app.fr/api/* here as is (deploy/caddy/www.caddy).
 */
@RestController
class RootController {

    private final String version;

    RootController(@Value("${eactes.version:dev}") String version) {
        this.version = version;
    }

    @GetMapping("/")
    Map<String, String> root() {
        return Map.of("service", "eactes-api", "version", version);
    }
}

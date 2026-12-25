package fr.alex_app.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.yaml.snakeyaml.Yaml;

/** The hand-written contract (static/openapi.yaml) and the controllers describe the same operations. */
class SpecContractTests extends IntegrationTest {

    private static final Set<String> METHODS = Set.of("get", "post", "put", "delete", "patch");

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping mappings;

    @Test
    void everyOperationOfTheSpecIsImplementedAndViceVersa() throws Exception {
        Set<String> spec = new TreeSet<>();
        try (InputStream in = getClass().getResourceAsStream("/static/openapi.yaml")) {
            Map<String, Map<String, Object>> paths = new Yaml().<Map<String, Map<String, Map<String, Object>>>>load(in)
                    .get("paths");
            paths.forEach((path, ops) -> ops.keySet().stream().filter(METHODS::contains)
                    .forEach(m -> spec.add(m.toUpperCase() + " " + path)));
        }
        Set<String> code = new TreeSet<>();
        mappings.getHandlerMethods().forEach((info, handler) -> {
            if (!handler.getBeanType().getPackageName().startsWith("fr.alex_app.api")
                    || handler.getBeanType().getSimpleName().equals("RootController")) {
                return;
            }
            info.getPatternValues().forEach(pattern -> info.getMethodsCondition().getMethods()
                    .forEach(method -> code.add(method.name() + " " + (pattern.isEmpty() ? "/" : pattern))));
        });
        assertThat(code).isEqualTo(spec);
    }
}

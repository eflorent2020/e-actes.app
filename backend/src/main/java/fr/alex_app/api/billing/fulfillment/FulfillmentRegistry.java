package fr.alex_app.api.billing.fulfillment;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import fr.alex_app.api.billing.catalog.BillingProduct;

/** Every Fulfillment bean, by code: a product naming an unknown code is refused when saved. */
@Component
public class FulfillmentRegistry {

    private final Map<String, Fulfillment> byCode;

    public FulfillmentRegistry(List<Fulfillment> fulfillments) {
        this.byCode = fulfillments.stream().collect(Collectors.toMap(Fulfillment::code, Function.identity()));
    }

    public boolean known(String code) {
        return byCode.containsKey(code);
    }

    public List<Fulfillment> of(BillingProduct product) {
        return product.fulfillments().stream().map(byCode::get).filter(java.util.Objects::nonNull).toList();
    }

    /** Both products' fulfillments, once each (a change of level). */
    public List<Fulfillment> union(BillingProduct a, BillingProduct b) {
        java.util.LinkedHashSet<Fulfillment> all = new java.util.LinkedHashSet<>(of(a));
        all.addAll(of(b));
        return List.copyOf(all);
    }

    /** Unknown codes and each fulfillment's own objections. */
    public List<String> problems(BillingProduct product) {
        List<String> out = new ArrayList<>();
        product.fulfillments().stream().filter(c -> !byCode.containsKey(c)).forEach(c -> out.add("unknown fulfillment " + c));
        of(product).forEach(f -> out.addAll(f.validateConfig(product)));
        return out;
    }
}

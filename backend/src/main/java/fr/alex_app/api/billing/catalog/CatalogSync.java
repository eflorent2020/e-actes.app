package fr.alex_app.api.billing.catalog;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import fr.alex_app.api.billing.admin.PriceCheck;
import fr.alex_app.api.billing.payments.PaymentProvider;
import fr.alex_app.api.billing.payments.Payments;

/**
 * The catalogue of the base is the only source of prices; the providers' catalogues follow it (MODOP-Stripe.md):
 * each price of ours gets its provider price on each channel (live, test), created with its product when
 * missing, archived when no longer sold. `reconcile` catches up what a provider outage left behind.
 */
@Component
public class CatalogSync {

    private static final Logger log = LoggerFactory.getLogger(CatalogSync.class);

    private final ProductRepository products;
    private final Payments payments;

    public CatalogSync(ProductRepository products, Payments payments) {
        this.products = products;
        this.payments = payments;
    }

    /** After the caller's transaction commits (now, without one). */
    void afterCommit(Runnable work) {
        Runnable guarded = () -> {
            try {
                work.run();
            } catch (RuntimeException e) {
                log.warn("catalogue sync with the payment provider failed (reconcile will catch up): {}", e.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    guarded.run();
                }
            });
        } else {
            guarded.run();
        }
    }

    /** The provider prices of one price, on every channel that is on and does not hold it yet. */
    public void price(UUID priceId) {
        products.price(priceId).ifPresent(p -> payments.all().forEach(channel -> ensure(p, channel)));
    }

    void archive(BillingPrice price) {
        for (PaymentProvider channel : payments.all()) {
            String ref = price.ref(channel.live());
            if (ref != null) {
                channel.archivePrice(ref);
            }
        }
    }

    /**
     * Every active price on every channel: created where missing, then compared with ours (amount VAT included,
     * currency, interval, active). Returns one line per price and channel.
     */
    public List<Map<String, Object>> reconcile() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (BillingPrice price : products.activePrices()) {
            for (PaymentProvider channel : payments.all()) {
                Map<String, Object> line = new LinkedHashMap<>();
                line.put("priceId", price.id());
                line.put("channel", channel.live() ? "live" : "test");
                try {
                    String before = price.ref(channel.live());
                    String ref = ensure(price, channel);
                    line.put("externalPriceRef", ref);
                    line.put("created", before == null);
                    line.put("differences", PriceCheck.differences(price, ref, channel.checkPrice(ref)));
                } catch (RuntimeException e) {
                    line.put("error", e.getMessage());
                }
                out.add(line);
            }
        }
        return out;
    }

    private String ensure(BillingPrice price, PaymentProvider channel) {
        String ref = price.ref(channel.live());
        if (ref != null) {
            return ref;
        }
        BillingProduct product = products.product(price.productId()).orElseThrow();
        ref = channel.ensurePrice(new PaymentProvider.PriceSpec(product.code(), product.displayName(),
                price.id().toString(), price.billingInterval().name(), price.amountHtCents(), price.vatRateBp(),
                price.amountHtCents() + price.vatCents()));
        products.setExternalRef(price.id(), ref, channel.live());
        return ref;
    }
}

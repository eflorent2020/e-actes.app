package fr.alex_app.api.account;

import static fr.alex_app.api.common.Sql.instant;
import static fr.alex_app.api.common.Sql.ts;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import fr.alex_app.api.account.AccountDtos.Billing;

/**
 * alex.billing_profile. One row per account, keyed by it: a profile is never created for somebody else, and it
 * disappears with the account (ON DELETE CASCADE).
 */
@Repository
public class BillingRepository {

    private final JdbcClient jdbc;

    public BillingRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** The stored profile, empty while the lawyer never filled it. */
    public Optional<Billing> find(UUID userId) {
        return jdbc.sql("""
                SELECT company, address_line1, address_line2, postal_code, city, country, siren, siret, vat_number,
                    updated_at FROM billing_profile
                WHERE user_id = :user""")
                .param("user", userId)
                .query((rs, n) -> new Billing(rs.getString("company"), new PostalAddress(rs.getString("address_line1"),
                        rs.getString("address_line2"), rs.getString("postal_code"), rs.getString("city"),
                        rs.getString("country")),
                        rs.getString("siren"), rs.getString("siret"), rs.getString("vat_number"),
                        instant(rs, "updated_at")))
                .optional();
    }

    /** Create or replace: the form always posts the whole profile, there is no partial update. */
    public Billing save(UUID userId, Billing profile, Instant now) {
        jdbc.sql("""
                INSERT INTO billing_profile (user_id, company, address_line1, address_line2, postal_code, city,
                    country, siren, siret, vat_number, created_at, updated_at)
                VALUES (:user, :company, :line1, :line2, :postal, :city, :country, :siren, :siret, :vat, :now, :now)
                ON CONFLICT (user_id) DO UPDATE SET company = EXCLUDED.company,
                    address_line1 = EXCLUDED.address_line1, address_line2 = EXCLUDED.address_line2,
                    postal_code = EXCLUDED.postal_code, city = EXCLUDED.city, country = EXCLUDED.country,
                    siren = EXCLUDED.siren, siret = EXCLUDED.siret, vat_number = EXCLUDED.vat_number,
                    updated_at = :now""")
                .param("user", userId).param("company", profile.company())
                .param("line1", profile.address().line1()).param("line2", profile.address().line2())
                .param("postal", profile.address().postalCode()).param("city", profile.address().city())
                .param("country", profile.address().country())
                .param("siren", profile.siren()).param("siret", profile.siret()).param("vat", profile.vatNumber())
                .param("now", ts(now)).update();
        return new Billing(profile.company(), profile.address(), profile.siren(), profile.siret(),
                profile.vatNumber(), now);
    }
}

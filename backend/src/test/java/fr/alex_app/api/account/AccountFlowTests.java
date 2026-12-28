package fr.alex_app.api.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import fr.alex_app.api.IntegrationTest;
import jakarta.servlet.http.Cookie;

class AccountFlowTests extends IntegrationTest {

    @Test
    void registerConfirmLogsInThenLogoutEndsTheSession() throws Exception {
        String email = uniqueEmail();
        mvc.perform(postJson("/auth/register", """
                {"email":"%s","password":"%s","acceptTerms":true,"locale":"en"}""".formatted(email.toUpperCase(), PASSWORD)))
                .andExpect(status().isAccepted());
        // not confirmed yet: the right password says so, nothing else does
        mvc.perform(postJson("/auth/login", login(email, PASSWORD)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"));

        MvcResult confirmed = mvc.perform(postJson("/auth/verify-email",
                "{\"token\":\"" + emailedToken(email, "VERIFY_EMAIL") + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.roles[0]").value("USER"))
                .andExpect(jsonPath("$.locale").value("en"))
                .andExpect(cookie().httpOnly(SESSION, true))
                .andExpect(cookie().secure(SESSION, true))
                .andExpect(cookie().path(SESSION, "/"))
                .andExpect(cookie().sameSite(SESSION, "Lax"))
                .andReturn();
        Cookie session = session(confirmed);
        mvc.perform(get("/account").cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.emailVerified").value(true));

        // the link is single use
        mvc.perform(postJson("/auth/verify-email", "{\"token\":\"" + emailedToken(email, "VERIFY_EMAIL") + "\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_TOKEN"));

        mvc.perform(postJson("/auth/logout", "{}").cookie(session)).andExpect(status().isNoContent())
                .andExpect(cookie().maxAge(SESSION, 0));
        mvc.perform(get("/account").cookie(session)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void registeringAnExistingAddressAnswersTheSameAndWarnsTheOwner() throws Exception {
        String email = uniqueEmail();
        registeredUser(email);
        mvc.perform(postJson("/auth/register", """
                {"email":"%s","password":"another long password","acceptTerms":true}""".formatted(email)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.message").value("If the address can receive it, an email is on its way."));
        assertThat(emails(email, "ALREADY_REGISTERED")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE email = ?", Integer.class, email))
                .isEqualTo(1);
    }

    @Test
    void passwordPolicyAndCsrfAreEnforced() throws Exception {
        String email = uniqueEmail();
        mvc.perform(postJson("/auth/register", """
                {"email":"%s","password":"short","acceptTerms":true}""".formatted(email)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].code").value("TOO_SHORT"));
        mvc.perform(postJson("/auth/register", """
                {"email":"%s","password":"%s","acceptTerms":true}""".formatted(email, email)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].code").value("SAME_AS_EMAIL"));
        mvc.perform(postJson("/auth/register", """
                {"email":"%s","password":"%s","acceptTerms":false}""".formatted(email, PASSWORD)))
                .andExpect(status().isBadRequest());
        // no X-XSRF-TOKEN: refused before anything happens
        mvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"%s","password":"%s","acceptTerms":true}""".formatted(email, PASSWORD)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_FAILED"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE email = ?", Integer.class, email))
                .isZero();
    }

    @Test
    void fiveWrongPasswordsLockTheAccountWithoutSayingSo() throws Exception {
        String email = uniqueEmail();
        registeredUser(email);
        for (int i = 0; i < 5; i++) {
            mvc.perform(postJson("/auth/login", login(email, "wrong password " + i)))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        }
        // locked: even the right password gets the same answer as an unknown address
        mvc.perform(postJson("/auth/login", login(email, PASSWORD)))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        mvc.perform(postJson("/auth/login", login(uniqueEmail(), PASSWORD)))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void passwordResetRevokesSessionsAndTheLinkWorksOnce() throws Exception {
        String email = uniqueEmail();
        Cookie session = registeredUser(email);
        mvc.perform(postJson("/auth/password/forgot", "{\"email\":\"" + email + "\"}")).andExpect(status().isAccepted());
        mvc.perform(postJson("/auth/password/forgot", "{\"email\":\"" + uniqueEmail() + "\"}"))
                .andExpect(status().isAccepted());
        String token = emailedToken(email, "RESET_PASSWORD");

        // a password breaking the policy leaves the link usable (the transaction rolls back)
        mvc.perform(postJson("/auth/password/reset", "{\"token\":\"" + token + "\",\"newPassword\":\"short\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(postJson("/auth/password/reset",
                "{\"token\":\"" + token + "\",\"newPassword\":\"a brand new long password\"}"))
                .andExpect(status().isNoContent());
        mvc.perform(postJson("/auth/password/reset",
                "{\"token\":\"" + token + "\",\"newPassword\":\"yet another long password\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_TOKEN"));

        mvc.perform(get("/account").cookie(session)).andExpect(status().isUnauthorized());
        mvc.perform(postJson("/auth/login", login(email, PASSWORD))).andExpect(status().isUnauthorized());
        mvc.perform(postJson("/auth/login", login(email, "a brand new long password"))).andExpect(status().isOk());
        assertThat(emails(email, "PASSWORD_CHANGED")).isEqualTo(1);
    }

    @Test
    void changingThePasswordKeepsOnlyTheCurrentSession() throws Exception {
        String email = uniqueEmail();
        Cookie first = registeredUser(email);
        Cookie second = session(mvc.perform(postJson("/auth/login", login(email, PASSWORD))).andReturn());
        mvc.perform(put("/account/password").cookie(second).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"nope nope nope\",\"newPassword\":\"a brand new long password\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("WRONG_PASSWORD"));
        mvc.perform(put("/account/password").cookie(second).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"" + PASSWORD + "\",\"newPassword\":\"a brand new long password\"}"))
                .andExpect(status().isNoContent());
        mvc.perform(get("/account").cookie(second)).andExpect(status().isOk());
        mvc.perform(get("/account").cookie(first)).andExpect(status().isUnauthorized());
    }

    @Test
    void deletionNeedsThePasswordThenTheEmailedLink() throws Exception {
        String email = uniqueEmail();
        Cookie session = registeredUser(email);
        mvc.perform(postJson("/account/deletion", "{\"password\":\"not my password\"}").cookie(session))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("WRONG_PASSWORD"));
        mvc.perform(postJson("/account/deletion", "{\"password\":\"" + PASSWORD + "\"}").cookie(session))
                .andExpect(status().isAccepted());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE email = ?", Integer.class, email)).isOne();

        // confirmed from another device: no session needed
        mvc.perform(postJson("/account/deletion/confirm",
                "{\"token\":\"" + emailedToken(email, "CONFIRM_DELETION") + "\"}"))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE email = ?", Integer.class, email)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_session s WHERE NOT EXISTS "
                + "(SELECT 1 FROM app_user u WHERE u.id = s.user_id)", Integer.class)).isZero();
        assertThat(emails(email, "ACCOUNT_DELETED")).isOne();
        mvc.perform(get("/account").cookie(session)).andExpect(status().isUnauthorized());
    }

    @Test
    void adminsManageRolesButCannotDemoteThemselves() throws Exception {
        String adminEmail = uniqueEmail();
        Cookie admin = adminSession(adminEmail);
        String email = uniqueEmail();
        Cookie user = registeredUser(email);
        String userId = jdbc.queryForObject("SELECT id::text FROM app_user WHERE email = ?", String.class, email);
        String adminId = jdbc.queryForObject("SELECT id::text FROM app_user WHERE email = ?", String.class, adminEmail);

        mvc.perform(get("/admin/users").cookie(user)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(put("/admin/users/" + userId + "/roles").cookie(admin).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"FREEBIE\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles[0]").value("FREEBIE"))
                .andExpect(jsonPath("$.roles[1]").value("USER"));
        mvc.perform(get("/admin/users").param("role", "FREEBIE").param("q", email.substring(0, 13)).cookie(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].email").value(email));
        mvc.perform(get("/admin/users").param("q", "%").cookie(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(put("/admin/users/" + adminId + "/roles").cookie(admin).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"USER\"]}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CANNOT_DEMOTE_SELF"));
        mvc.perform(put("/admin/users/" + userId + "/roles").cookie(admin).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"ROOT\"]}"))
                .andExpect(status().isBadRequest());
    }

    private static String login(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }

    @Test
    void theSessionsAreListedAndTheOthersCanBeSignedOut() throws Exception {
        String email = uniqueEmail();
        Cookie first = registeredUser(email);
        String login = "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}";
        Cookie second = session(mvc.perform(postJson("/auth/login", login).header("User-Agent", "Firefox/140 (Windows)"))
                .andReturn());
        Cookie third = session(mvc.perform(postJson("/auth/login", login)).andReturn());

        MvcResult listed = mvc.perform(get("/account/sessions").cookie(second)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[?(@.current == true)].userAgent").value("Firefox/140 (Windows)"))
                .andReturn();
        Number currentId = com.jayway.jsonpath.JsonPath.<java.util.List<Number>>read(
                listed.getResponse().getContentAsString(), "$[?(@.current == true)].id").get(0);
        Number otherId = com.jayway.jsonpath.JsonPath.<java.util.List<Number>>read(
                listed.getResponse().getContentAsString(), "$[?(@.current == false)].id").get(0);

        // not the current one here (POST /auth/logout), not someone else's
        mvc.perform(delete("/account/sessions/" + currentId).cookie(second).with(csrf()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].code").value("CURRENT_SESSION"));
        Cookie stranger = registeredUser(uniqueEmail());
        mvc.perform(delete("/account/sessions/" + otherId).cookie(stranger).with(csrf())).andExpect(status().isNotFound());

        mvc.perform(delete("/account/sessions/" + otherId).cookie(second).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/account/sessions").cookie(second)).andExpect(jsonPath("$.length()").value(2));

        // sign out everywhere else: the asking session stays
        mvc.perform(delete("/account/sessions").cookie(second).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/account").cookie(second)).andExpect(status().isOk());
        mvc.perform(get("/account").cookie(first)).andExpect(status().isUnauthorized());
        mvc.perform(get("/account").cookie(third)).andExpect(status().isUnauthorized());
    }
}

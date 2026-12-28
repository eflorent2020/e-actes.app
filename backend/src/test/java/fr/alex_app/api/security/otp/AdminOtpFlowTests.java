package fr.alex_app.api.security.otp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;

import fr.alex_app.api.IntegrationTest;
import jakarta.servlet.http.Cookie;

/** CONCEPTION-admin-otp.md §A9. */
class AdminOtpFlowTests extends IntegrationTest {

    @Test
    void anAdminWithoutSecondFactorKeepsTheAccountButNotTheAdministration() throws Exception {
        Cookie admin = registeredUser(uniqueEmail(), "USER", "ADMIN");
        mvc.perform(get("/account").cookie(admin)).andExpect(status().isOk());
        mvc.perform(get("/admin/users").cookie(admin)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MFA_ENROLLMENT_REQUIRED"));
        mvc.perform(get("/auth/otp/status").cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.required").value(true)).andExpect(jsonPath("$.enrolled").value(false));
    }

    @Test
    void enrolmentThenLoginNeedsTheCodeAndOnlyTheCode() throws Exception {
        String email = uniqueEmail();
        Cookie first = registeredUser(email, "USER", "ADMIN");
        mvc.perform(postJson("/auth/otp/enroll", "{\"password\":\"wrong password here\"}").cookie(first))
                .andExpect(status().isBadRequest());
        MvcResult enrolled = mvc.perform(postJson("/auth/otp/enroll", "{\"password\":\"" + PASSWORD + "\"}")
                .cookie(first)).andExpect(status().isOk())
                .andExpect(jsonPath("$.otpauthUri").value(org.hamcrest.Matchers.startsWith("otpauth://totp/")))
                .andReturn();
        OTP_SECRETS.put(email, JsonPath.read(enrolled.getResponse().getContentAsString(), "$.secretBase32"));
        mvc.perform(postJson("/auth/otp/enroll/confirm", "{\"code\":\"000000\"}").cookie(first))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_OTP"));
        MvcResult confirmed = mvc.perform(postJson("/auth/otp/enroll/confirm",
                "{\"code\":\"" + otpCode(email) + "\"}").cookie(first)).andExpect(status().isOk()).andReturn();
        List<String> codes = JsonPath.read(confirmed.getResponse().getContentAsString(), "$.recoveryCodes");
        assertThat(codes).hasSize(10).allMatch(c -> c.matches("[A-Z2-9]{5}-[A-Z2-9]{5}"));
        // the session is replaced: the old cookie is worthless, the new one is verified
        Cookie verified = session(confirmed);
        mvc.perform(get("/account").cookie(first)).andExpect(status().isUnauthorized());
        mvc.perform(get("/admin/users").cookie(verified)).andExpect(status().isOk());
        // the secret is never shown again
        mvc.perform(get("/auth/otp/status").cookie(verified)).andExpect(status().isOk())
                .andExpect(jsonPath("$.enrolled").value(true)).andExpect(jsonPath("$.secretBase32").doesNotExist())
                .andExpect(jsonPath("$.recoveryCodesRemaining").value(10));
        assertThat(emails(email, "ADMIN_OTP_ENABLED")).isEqualTo(1);

        // a new login: pending until the code
        MvcResult login = mvc.perform(postJson("/auth/login", login(email)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mfaRequired").value(true)).andReturn();
        Cookie pending = session(login);
        mvc.perform(get("/account").cookie(pending)).andExpect(status().isOk());
        mvc.perform(get("/account/devices").cookie(pending)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("MFA_REQUIRED"));
        mvc.perform(get("/admin/users").cookie(pending)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("MFA_REQUIRED"));
        MvcResult ok = mvc.perform(postJson("/auth/otp/verify", "{\"code\":\"" + otpCode(email) + "\"}").cookie(pending))
                .andExpect(status().isNoContent()).andReturn();
        Cookie in = session(ok);
        mvc.perform(get("/admin/users").cookie(in)).andExpect(status().isOk());
        mvc.perform(get("/account").cookie(pending)).andExpect(status().isUnauthorized());

        // a recovery code works once
        Cookie again = session(mvc.perform(postJson("/auth/login", login(email))).andReturn());
        mvc.perform(postJson("/auth/otp/verify", "{\"recoveryCode\":\"" + codes.get(0).toLowerCase() + "\"}")
                .cookie(again)).andExpect(status().isNoContent());
        Cookie third = session(mvc.perform(postJson("/auth/login", login(email))).andReturn());
        mvc.perform(postJson("/auth/otp/verify", "{\"recoveryCode\":\"" + codes.get(0) + "\"}").cookie(third))
                .andExpect(status().isBadRequest());
        assertThat(emails(email, "ADMIN_OTP_RECOVERY_USED")).isEqualTo(1);
    }

    @Test
    void aCodeServesOnceAndTooManyFailuresLockTheFactor() throws Exception {
        String email = uniqueEmail();
        adminSession(email);
        Cookie pending = session(mvc.perform(postJson("/auth/login", login(email))).andReturn());
        String code = otpCode(email);
        Cookie in = session(mvc.perform(postJson("/auth/otp/verify", "{\"code\":\"" + code + "\"}").cookie(pending))
                .andExpect(status().isNoContent()).andReturn());
        Cookie other = session(mvc.perform(postJson("/auth/login", login(email))).andReturn());
        mvc.perform(postJson("/auth/otp/verify", "{\"code\":\"" + code + "\"}").cookie(other))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_OTP"));
        for (int i = 0; i < 3; i++) {
            mvc.perform(postJson("/auth/otp/verify", "{\"code\":\"000000\"}").cookie(other))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(postJson("/auth/otp/verify", "{\"code\":\"000000\"}").cookie(other))
                .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("OTP_LOCKED"))
                .andExpect(header().exists("Retry-After"));
        // locked: even the right code waits
        mvc.perform(postJson("/auth/otp/verify", "{\"code\":\"" + otpCode(email) + "\"}").cookie(other))
                .andExpect(status().isTooManyRequests());
        assertThat(emails(email, "ADMIN_OTP_FAILURES")).isEqualTo(1);
        // another administrator unlocks it (sensitive action)
        Cookie helper = adminSession(uniqueEmail());
        String id = jdbc.queryForObject("SELECT id::text FROM app_user WHERE email = ?", String.class, email);
        mvc.perform(postJson("/admin/users/" + id + "/otp/unlock", "{}").cookie(helper))
                .andExpect(status().isNoContent());
        mvc.perform(postJson("/auth/otp/verify", "{\"code\":\"" + otpCode(email) + "\"}").cookie(other))
                .andExpect(status().isNoContent());
        assertThat(in).isNotNull();
    }

    @Test
    void sensitiveActionsNeedAFreshCodeAndAreAnnounced() throws Exception {
        String email = uniqueEmail();
        Cookie admin = adminSession(email);
        String target = jdbc.queryForObject("SELECT id::text FROM app_user WHERE email = ?", String.class, email);
        String userEmail = uniqueEmail();
        registeredUser(userEmail);
        String userId = jdbc.queryForObject("SELECT id::text FROM app_user WHERE email = ?", String.class, userEmail);
        // the step-up of the enrolment is more than 5 minutes old
        jdbc.update("UPDATE user_session SET mfa_step_up_at = now() - interval '6 minutes' WHERE user_id = ?::uuid",
                target);
        mvc.perform(put("/admin/users/" + userId + "/roles").cookie(admin).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"CUSTOMER\"]}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("STEP_UP_REQUIRED"));
        mvc.perform(postJson("/auth/otp/step-up", "{\"code\":\"" + otpCode(email) + "\"}").cookie(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.validUntil").exists());
        int before = emails(email, "ADMIN_SENSITIVE_ACTION");
        mvc.perform(put("/admin/users/" + userId + "/roles").cookie(admin).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"CUSTOMER\"]}"))
                .andExpect(status().isOk());
        assertThat(emails(email, "ADMIN_SENSITIVE_ACTION")).isEqualTo(before + 1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM admin_event WHERE admin_id = ?::uuid AND target = ?",
                Integer.class, target, "/admin/users/" + userId + "/roles")).isEqualTo(1);
        // reading needs no step-up
        jdbc.update("UPDATE user_session SET mfa_step_up_at = NULL WHERE user_id = ?::uuid", target);
        mvc.perform(get("/admin/users").cookie(admin)).andExpect(status().isOk());
    }

    @Test
    void theVerificationExpiresAfterTwelveHours() throws Exception {
        String email = uniqueEmail();
        Cookie admin = adminSession(email);
        jdbc.update("""
                UPDATE user_session SET mfa_verified_at = now() - interval '13 hours'
                WHERE user_id = (SELECT id FROM app_user WHERE email = ?)""", email);
        mvc.perform(get("/admin/users").cookie(admin)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("MFA_REQUIRED"));
        mvc.perform(get("/account").cookie(admin)).andExpect(status().isOk());
        Cookie renewed = session(mvc.perform(postJson("/auth/otp/verify", "{\"code\":\"" + otpCode(email) + "\"}")
                .cookie(admin)).andExpect(status().isNoContent()).andReturn());
        mvc.perform(get("/admin/users").cookie(renewed)).andExpect(status().isOk());
    }

    @Test
    void anotherAdminResetsALostFactorAndClosesItsSessions() throws Exception {
        String lostEmail = uniqueEmail();
        Cookie lost = adminSession(lostEmail);
        Cookie helper = adminSession(uniqueEmail());
        String id = jdbc.queryForObject("SELECT id::text FROM app_user WHERE email = ?", String.class, lostEmail);
        mvc.perform(get("/admin/users/" + id + "/otp").cookie(helper)).andExpect(status().isOk())
                .andExpect(jsonPath("$.enrolled").value(true));
        mvc.perform(delete("/admin/users/" + id + "/otp").cookie(helper).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"phone lost\"}"))
                .andExpect(status().isNoContent());
        mvc.perform(get("/account").cookie(lost)).andExpect(status().isUnauthorized());
        assertThat(emails(lostEmail, "ADMIN_OTP_RESET")).isEqualTo(1);
        // back to an admin without factor: login without code, administration closed until enrolment
        Cookie back = session(mvc.perform(postJson("/auth/login", login(lostEmail)))
                .andExpect(jsonPath("$.mfaRequired").value(false)).andReturn());
        mvc.perform(get("/admin/users").cookie(back)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("MFA_ENROLLMENT_REQUIRED"));
    }

    @Test
    void nothingChangesForOtherAccounts() throws Exception {
        String email = uniqueEmail();
        registeredUser(email, "USER", "CUSTOMER");
        MvcResult login = mvc.perform(postJson("/auth/login", login(email))).andExpect(status().isOk())
                .andExpect(jsonPath("$.mfaRequired").value(false)).andReturn();
        Cookie in = session(login);
        mvc.perform(get("/account/devices").cookie(in)).andExpect(status().isOk());
        mvc.perform(postJson("/auth/otp/enroll", "{\"password\":\"" + PASSWORD + "\"}").cookie(in))
                .andExpect(status().isForbidden());
    }

    private static String login(String email) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}";
    }
}

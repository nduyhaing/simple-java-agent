package com.simplejavaagent.usage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;

import com.simplejavaagent.DatabaseTest;
import com.simplejavaagent.account.Account;
import com.simplejavaagent.account.Account.Role;
import com.simplejavaagent.usage.UsageRepository.Purpose;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class UsageDatabaseTest extends DatabaseTest {

    @Autowired
    private UsageRepository usage;

    @Test
    void dailyLimitStartsAgainAtMidnightInTheChosenTimeZone() {
        Account person = account("person", Role.USER);
        ZoneId zone = ZoneId.of(TIME_ZONE);
        OffsetDateTime midnight = LocalDate.now(zone).atStartOfDay(zone).toOffsetDateTime();
        use(person, Purpose.ANSWER, 1000, 1, midnight.minusSeconds(1));
        use(person, Purpose.ANSWER, 20, 3, midnight);
        use(account("other", Role.USER), Purpose.ANSWER, 500, 1, midnight);

        assertThat(usage.usedToday(person.id())).isEqualTo(23);

        usage.add(person.id(), assistant(), "model", Purpose.TITLE, 5, 2);
        assertThat(usage.usedToday(person.id())).isEqualTo(30);
    }

    @Test
    void reportsDaysInTheTimeZoneOfTheReader() throws Exception {
        Account admin = account("admin", Role.ADMIN);
        use(admin, Purpose.ANSWER, 1, 1, OffsetDateTime.parse("2026-05-01T16:59:59Z")); // Still May 1 in Vietnam.
        use(admin, Purpose.ANSWER, 10, 2, OffsetDateTime.parse("2026-05-01T17:00:00Z"));
        use(admin, Purpose.TITLE, 30, 4, OffsetDateTime.parse("2026-05-02T16:59:59Z"));
        use(admin, Purpose.ANSWER, 100, 5, OffsetDateTime.parse("2026-05-04T03:00:00Z"));
        use(admin, Purpose.ANSWER, 1, 1, OffsetDateTime.parse("2026-05-04T17:00:00Z")); // May 5 already.

        mvc.perform(get("/api/admin/usage?from=2026-05-02&to=2026-05-04&zone=Asia/Saigon").with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days.length()").value(3))
                .andExpect(jsonPath("$.days[0].day").value("2026-05-02"))
                .andExpect(jsonPath("$.days[0].replies").value(1))
                .andExpect(jsonPath("$.days[0].promptTokens").value(40))
                .andExpect(jsonPath("$.days[0].completionTokens").value(6))
                .andExpect(jsonPath("$.days[1].promptTokens").value(0))
                .andExpect(jsonPath("$.days[2].promptTokens").value(100))
                .andExpect(jsonPath("$.accounts[0].name").value("admin"))
                .andExpect(jsonPath("$.accounts[0].promptTokens").value(140))
                .andExpect(jsonPath("$.agents[0].name").value("Assistant"))
                .andExpect(jsonPath("$.agents[0].completionTokens").value(11))
                .andExpect(jsonPath("$.models[0].replies").value(2));
    }

    @Test
    void keepsTheUsageOfDeletedAccounts() {
        Account person = account("person", Role.USER);
        usage.add(person.id(), assistant(), "model", Purpose.ANSWER, 7, 3);
        accounts.delete(person.id());

        assertThat(usage.byAccount(Period.of(null, null, "UTC"))).singleElement().satisfies(total -> {
            assertThat(total.name()).isEqualTo("(deleted)");
            assertThat(total.promptTokens()).isEqualTo(7);
        });
    }

    private void use(Account account, Purpose purpose, long promptTokens, long completionTokens, OffsetDateTime at) {
        jdbc.sql("""
                INSERT INTO token_usage (account_id, agent_id, model, purpose, prompt_tokens, completion_tokens, created_at)
                VALUES (:account, :agent, 'model', :purpose, :prompt, :completion, :at)
                """)
                .param("account", account.id()).param("agent", assistant()).param("purpose", purpose.name())
                .param("prompt", promptTokens).param("completion", completionTokens).param("at", at)
                .update();
    }
}

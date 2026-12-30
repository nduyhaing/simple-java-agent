package com.simplejavaagent.usage;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Tokens used by the models. */
@Repository
public class UsageRepository {

    /** What a model was asked for. */
    public enum Purpose { ANSWER, TITLE, SUMMARY }

    public record Total(String name, long replies, long promptTokens, long completionTokens) {
    }

    public record Day(LocalDate day, long tokens) {
    }

    private static final String TOTALS = """
            count(*) FILTER (WHERE purpose = 'ANSWER') AS replies, sum(prompt_tokens) AS prompt_tokens, sum(completion_tokens) AS completion_tokens
            FROM token_usage u
            """;
    private static final String SINCE = " WHERE u.created_at >= now() - make_interval(days => :days) ";

    private final JdbcClient jdbc;

    UsageRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void add(UUID accountId, UUID agentId, String model, Purpose purpose, long promptTokens, long completionTokens) {
        jdbc.sql("""
                INSERT INTO token_usage (account_id, agent_id, model, purpose, prompt_tokens, completion_tokens)
                VALUES (:accountId, :agentId, :model, :purpose, :promptTokens, :completionTokens)
                """)
                .param("accountId", accountId).param("agentId", agentId).param("model", model)
                .param("purpose", purpose.name())
                .param("promptTokens", promptTokens).param("completionTokens", completionTokens)
                .update();
    }

    public long usedToday(UUID accountId) {
        return jdbc.sql("""
                SELECT coalesce(sum(prompt_tokens + completion_tokens), 0) FROM token_usage
                WHERE account_id = :id AND created_at >= date_trunc('day', now())
                """).param("id", accountId).query(Long.class).single();
    }

    List<Day> byDay(int days) {
        return jdbc.sql("SELECT created_at::date AS day, sum(prompt_tokens + completion_tokens) AS tokens "
                + "FROM token_usage u" + SINCE + "GROUP BY 1 ORDER BY 1")
                .param("days", days).query(Day.class).list();
    }

    List<Total> byAgent(int days) {
        return totals("SELECT coalesce(a.name, '(deleted)') AS name, " + TOTALS
                + "LEFT JOIN agent a ON a.id = u.agent_id" + SINCE + "GROUP BY u.agent_id, a.name", days);
    }

    List<Total> byAccount(int days) {
        return totals("SELECT coalesce(a.name, '(deleted)') AS name, " + TOTALS
                + "LEFT JOIN account a ON a.id = u.account_id" + SINCE + "GROUP BY u.account_id, a.name", days);
    }

    List<Total> byModel(int days) {
        return totals("SELECT u.model AS name, " + TOTALS + SINCE + "GROUP BY u.model", days);
    }

    private List<Total> totals(String sql, int days) {
        return jdbc.sql(sql + " ORDER BY sum(prompt_tokens + completion_tokens) DESC LIMIT 50")
                .param("days", days).query(Total.class).list();
    }
}

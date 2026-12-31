package com.simplejavaagent.usage;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Tokens used by the models. */
@Repository
public class UsageRepository {

    /** What a model was asked for. */
    public enum Purpose { ANSWER, TITLE, SUMMARY }

    public record Total(String name, long replies, long promptTokens, long completionTokens) {
    }

    public record Day(LocalDate day, long replies, long promptTokens, long completionTokens) {
    }

    private record Bucket(int number, long replies, long promptTokens, long completionTokens) {
    }

    private static final String TOTALS = """
            count(*) FILTER (WHERE purpose = 'ANSWER') AS replies,
            sum(prompt_tokens) AS prompt_tokens, sum(completion_tokens) AS completion_tokens
            FROM token_usage u
            """;
    private static final String WITHIN = " WHERE u.created_at >= :start AND u.created_at < :end ";

    private final JdbcClient jdbc;
    private final ZoneId zone;

    /** @param zone decides when a new day begins for the daily limits */
    UsageRepository(JdbcClient jdbc, @Value("${app.time-zone}") ZoneId zone) {
        this.jdbc = jdbc;
        this.zone = zone;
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
                WHERE account_id = :id AND created_at >= :start
                """)
                .param("id", accountId).param("start", LocalDate.now(zone).atStartOfDay(zone).toOffsetDateTime())
                .query(Long.class).single();
    }

    /** All days of the period, also those without any use. */
    List<Day> byDay(Period period) {
        List<LocalDate> days = period.days();
        // The database gets the start of each day, because it does not know all names of time zones.
        String starts = days.stream().map(day -> period.startOf(day).toString())
                .collect(Collectors.joining(",", "{", "}"));
        Map<Integer, Bucket> buckets = jdbc.sql("SELECT width_bucket(u.created_at, CAST(:starts AS timestamptz[])) AS number, "
                        + TOTALS + WITHIN + "GROUP BY 1")
                .param("starts", starts).param("start", period.start()).param("end", period.end())
                .query(Bucket.class).list().stream().collect(Collectors.toMap(Bucket::number, Function.identity()));
        return IntStream.range(0, days.size()).mapToObj(index -> {
            Bucket used = buckets.getOrDefault(index + 1, new Bucket(index + 1, 0, 0, 0));
            return new Day(days.get(index), used.replies(), used.promptTokens(), used.completionTokens());
        }).toList();
    }

    List<Total> byAgent(Period period) {
        return totals("SELECT coalesce(a.name, '(deleted)') AS name, " + TOTALS
                + "LEFT JOIN agent a ON a.id = u.agent_id" + WITHIN + "GROUP BY u.agent_id, a.name", period);
    }

    List<Total> byAccount(Period period) {
        return totals("SELECT coalesce(a.name, '(deleted)') AS name, " + TOTALS
                + "LEFT JOIN account a ON a.id = u.account_id" + WITHIN + "GROUP BY u.account_id, a.name", period);
    }

    List<Total> byModel(Period period) {
        return totals("SELECT u.model AS name, " + TOTALS + WITHIN + "GROUP BY u.model", period);
    }

    private List<Total> totals(String sql, Period period) {
        return jdbc.sql(sql + " ORDER BY sum(prompt_tokens + completion_tokens) DESC LIMIT 50")
                .param("start", period.start()).param("end", period.end()).query(Total.class).list();
    }
}

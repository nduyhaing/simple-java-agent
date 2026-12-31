package com.simplejavaagent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;

import java.util.List;
import java.util.UUID;

import com.simplejavaagent.account.Account;
import com.simplejavaagent.account.Account.Role;
import com.simplejavaagent.account.AccountRepository;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Runs the whole app with a real PostgreSQL, but without models. Tests are not in a transaction, as that would hide
 * connections that are never given back.
 *
 * <p>TEST_DB_URL names a database just for tests: they delete what is in it.
 */
@SpringBootTest(properties = {
        "spring.profiles.active=ollama",
        "spring.datasource.url=${TEST_DB_URL}",
        "spring.datasource.hikari.maximum-pool-size=3",
        "spring.datasource.hikari.connection-timeout=2000",
        "app.secret=only-for-tests-only-for-tests-only-for-tests",
        "app.time-zone=" + DatabaseTest.TIME_ZONE,
        "app.knowledge.check-every=1h"})
@AutoConfigureMockMvc
public abstract class DatabaseTest {

    /** 14 hours before UTC, so its days never begin together with those of the database. */
    protected static final String TIME_ZONE = "Pacific/Kiritimati";

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected JdbcClient jdbc;

    @Autowired
    protected AccountRepository accounts;

    @Autowired
    private HikariDataSource connections;

    @MockitoBean
    protected EmbeddingModel embedding;

    @BeforeAll
    static void skipWithoutDatabase() {
        assumeTrue(System.getenv("TEST_DB_URL") != null, "TEST_DB_URL is not set");
    }

    @BeforeEach
    void prepare() {
        for (String table : List.of("token_usage", "document", "account")) { // Their chats go with the accounts.
            jdbc.sql("DELETE FROM " + table).update();
        }
        jdbc.sql("DELETE FROM agent WHERE name <> 'Assistant'").update();
        jdbc.sql("DELETE FROM mcp_server WHERE name <> 'Web tools'").update();
        given(embedding.embed(anyString())).willAnswer(call -> {
            String question = call.getArgument(0);
            return vector(question.substring(question.lastIndexOf("Query:") + "Query:".length()));
        });
        given(embedding.embed(anyList(), any(), any())).willAnswer(call ->
                call.<List<Document>>getArgument(0).stream().map(document -> vector(document.getText())).toList());
    }

    /** A query that keeps its connection stops the whole app after a few calls. */
    @AfterEach
    void allConnectionsAreGivenBack() {
        assertThat(connections.getHikariPoolMXBean().getActiveConnections()).as("connections still in use").isZero();
    }

    protected Account account(String name, Role role) {
        Account account = new Account(UUID.randomUUID(), name, null, "hash", role, null, true);
        accounts.create(account);
        return account;
    }

    protected UUID assistant() {
        return jdbc.sql("SELECT id FROM agent WHERE name = 'Assistant'").query(UUID.class).single();
    }

    /** Texts that begin with the same letter mean the same. */
    private static float[] vector(String text) {
        float[] vector = new float[1024];
        vector[text.charAt(0)] = 1;
        return vector;
    }
}

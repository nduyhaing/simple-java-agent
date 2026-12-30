package com.simplejavaagent.account;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.simplejavaagent.account.Account.Role;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class AccountRepository {

    private final JdbcClient jdbc;

    AccountRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Account> findAll() {
        return jdbc.sql("SELECT * FROM account ORDER BY lower(name)").query(Account.class).list();
    }

    public Optional<Account> find(UUID id) {
        return jdbc.sql("SELECT * FROM account WHERE id = :id").param("id", id).query(Account.class).optional();
    }

    public Optional<Account> findByName(String name) {
        return jdbc.sql("SELECT * FROM account WHERE lower(name) = lower(:name)").param("name", name)
                .query(Account.class).optional();
    }

    public boolean isEmpty() {
        return jdbc.sql("SELECT NOT EXISTS (SELECT 1 FROM account)").query(Boolean.class).single();
    }

    /** Creates the first administrator. Returns false when there already is an account. */
    @Transactional
    public boolean createFirst(String name, String passwordHash) {
        jdbc.sql("LOCK TABLE account IN EXCLUSIVE MODE").update(); // Lets only one of two simultaneous requests win.
        if (!isEmpty()) {
            return false;
        }
        create(name, passwordHash, Role.ADMIN, null);
        return true;
    }

    public Account create(String name, String passwordHash, Role role, Long dailyTokenLimit) {
        return jdbc.sql("""
                INSERT INTO account (id, name, password_hash, role, daily_token_limit)
                VALUES (:id, :name, :passwordHash, :role, :dailyTokenLimit) RETURNING *
                """)
                .param("id", UUID.randomUUID()).param("name", name).param("passwordHash", passwordHash)
                .param("role", role.name()).param("dailyTokenLimit", dailyTokenLimit)
                .query(Account.class).single();
    }

    public void update(Account account) {
        jdbc.sql("""
                UPDATE account SET name = :name, password_hash = :passwordHash, role = :role,
                    daily_token_limit = :dailyTokenLimit
                WHERE id = :id
                """)
                .param("id", account.id()).param("name", account.name()).param("passwordHash", account.passwordHash())
                .param("role", account.role().name()).param("dailyTokenLimit", account.dailyTokenLimit())
                .update();
    }

    public void delete(UUID id) {
        jdbc.sql("DELETE FROM account WHERE id = :id").param("id", id).update();
    }
}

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
        create(new Account(UUID.randomUUID(), name, null, passwordHash, Role.ADMIN, null, true));
        return true;
    }

    public void create(Account account) {
        write("""
                INSERT INTO account (id, name, email, password_hash, role, daily_token_limit, active)
                VALUES (:id, :name, :email, :passwordHash, :role, :dailyTokenLimit, :active)
                """, account);
    }

    public void update(Account account) {
        write("""
                UPDATE account SET name = :name, email = :email, password_hash = :passwordHash, role = :role,
                    daily_token_limit = :dailyTokenLimit, active = :active
                WHERE id = :id
                """, account);
    }

    private void write(String sql, Account account) {
        jdbc.sql(sql)
                .param("id", account.id()).param("name", account.name()).param("email", account.email())
                .param("passwordHash", account.passwordHash()).param("role", account.role().name())
                .param("dailyTokenLimit", account.dailyTokenLimit()).param("active", account.active())
                .update();
    }

    public void delete(UUID id) {
        jdbc.sql("DELETE FROM account WHERE id = :id").param("id", id).update();
    }
}

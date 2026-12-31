package com.simplejavaagent.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import com.simplejavaagent.DatabaseTest;
import com.simplejavaagent.account.Account.Role;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

class AccountDatabaseTest extends DatabaseTest {

    @Test
    void createsTheFirstAdministratorOnlyOnce() {
        assertThat(accounts.createFirst("admin", "hash")).isTrue();
        assertThat(accounts.createFirst("second", "hash")).isFalse();

        assertThat(accounts.findAll()).singleElement().extracting(Account::role).isEqualTo(Role.ADMIN);
    }

    @Test
    void savesAllSettings() {
        Account person = new Account(UUID.randomUUID(), "Person", "person@example.com", "hash", Role.USER, 500L, true);
        accounts.create(person);
        assertThat(accounts.findByName("PERSON")).contains(person);

        Account changed = new Account(person.id(), "Other", null, "new hash", Role.ADMIN, null, false);
        accounts.update(changed);
        assertThat(accounts.find(person.id())).contains(changed);
    }

    @Test
    void namesAreUniqueInAnyCase() {
        account("Person", Role.USER);

        assertThatThrownBy(() -> account("person", Role.USER)).isInstanceOf(DuplicateKeyException.class);
    }
}

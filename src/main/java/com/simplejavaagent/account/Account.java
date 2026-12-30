package com.simplejavaagent.account;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/**
 * Someone who can sign in.
 *
 * @param email           for administrators to get in touch, or null
 * @param dailyTokenLimit most tokens the person may use per day, or null for no limit
 * @param active          whether the person may sign in
 */
public record Account(UUID id, String name, String email, String passwordHash, Role role, Long dailyTokenLimit,
        boolean active) implements UserDetails {

    public enum Role { ADMIN, USER }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role));
    }

    @Override
    public String getUsername() {
        return name;
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public boolean isEnabled() {
        return active;
    }

    /** Equal by id, so that all sessions of an account are found even after it was changed. */
    @Override
    public boolean equals(Object other) {
        return other instanceof Account account && id.equals(account.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return "Account[" + id + ", " + role + "]"; // Keeps the password hash out of logs.
    }
}

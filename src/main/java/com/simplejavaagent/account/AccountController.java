package com.simplejavaagent.account;

import java.util.List;
import java.util.UUID;

import com.simplejavaagent.account.Account.Role;
import com.simplejavaagent.web.NotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class AccountController {

    record AccountView(UUID id, String name, Role role, Long dailyTokenLimit) {

        static AccountView of(Account account) {
            return new AccountView(account.id(), account.name(), account.role(), account.dailyTokenLimit());
        }
    }

    record SessionView(boolean setupNeeded, AccountView account) {
    }

    record SetupRequest(@NotBlank @Size(max = 100) String name, @NotNull @Size(min = 8, max = 72) String password) {
    }

    /** @param password may be left out when changing an account, which keeps the current one */
    record AccountRequest(
            @NotBlank @Size(max = 100) String name,
            @Size(min = 8, max = 72) String password,
            @NotNull Role role,
            @Positive Long dailyTokenLimit) {
    }

    private final AccountRepository accounts;
    private final PasswordEncoder passwords;
    private final SessionRegistry sessions;

    AccountController(AccountRepository accounts, PasswordEncoder passwords, SessionRegistry sessions) {
        this.accounts = accounts;
        this.passwords = passwords;
        this.sessions = sessions;
    }

    /** Tells the page whether to show the setup form, the sign-in form or the app. */
    @GetMapping("/session")
    SessionView session(@AuthenticationPrincipal Account account) {
        return account == null
                ? new SessionView(accounts.isEmpty(), null)
                : new SessionView(false, AccountView.of(account));
    }

    @PostMapping("/setup")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setup(@Valid @RequestBody SetupRequest request) {
        if (!accounts.createFirst(request.name().strip(), passwords.encode(request.password()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The app is already set up");
        }
    }

    @GetMapping("/admin/accounts")
    List<AccountView> list() {
        return accounts.findAll().stream().map(AccountView::of).toList();
    }

    @PostMapping("/admin/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    AccountView create(@Valid @RequestBody AccountRequest request) {
        if (request.password() == null) {
            throw new IllegalArgumentException("A new account needs a password");
        }
        return AccountView.of(accounts.create(request.name().strip(), passwords.encode(request.password()),
                request.role(), request.dailyTokenLimit()));
    }

    @PutMapping("/admin/accounts/{id}")
    AccountView update(@PathVariable UUID id, @Valid @RequestBody AccountRequest request,
            @AuthenticationPrincipal Account me) {
        Account current = require(id);
        if (id.equals(me.id()) && request.role() != Role.ADMIN) {
            throw new IllegalArgumentException("You cannot take away your own administrator role");
        }
        Account changed = new Account(id, request.name().strip(),
                request.password() == null ? current.passwordHash() : passwords.encode(request.password()),
                request.role(), request.dailyTokenLimit());
        accounts.update(changed);
        signOut(changed); // Sessions hold a copy of the account, so the person signs in again to get the new one.
        return AccountView.of(changed);
    }

    @DeleteMapping("/admin/accounts/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id, @AuthenticationPrincipal Account me) {
        Account account = require(id);
        if (id.equals(me.id())) {
            throw new IllegalArgumentException("You cannot delete your own account");
        }
        accounts.delete(id);
        signOut(account);
    }

    private Account require(UUID id) {
        return accounts.find(id).orElseThrow(() -> new NotFoundException("Account not found"));
    }

    private void signOut(Account account) {
        sessions.getAllSessions(account, false).forEach(SessionInformation::expireNow);
    }
}

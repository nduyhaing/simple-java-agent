package com.simplejavaagent.account;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.simplejavaagent.account.Account.Role;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@WebMvcTest(AccountController.class)
@Import(SecurityConfig.class)
class AccessTest {

    private final Account admin = new Account(UUID.randomUUID(), "admin", null, "hash", Role.ADMIN, null, true);
    private final Account person = new Account(UUID.randomUUID(), "person", null, "hash", Role.USER, null, true);

    @Autowired
    private MockMvc mvc;

    @Autowired
    private PasswordEncoder passwords;

    @MockitoBean
    private AccountRepository accounts;

    @Test
    void strangersSeeOnlyWhetherSetupIsNeeded() throws Exception {
        given(accounts.isEmpty()).willReturn(true);

        mvc.perform(get("/api/session")).andExpect(status().isOk())
                .andExpect(jsonPath("$.setupNeeded").value(true))
                .andExpect(jsonPath("$.account").isEmpty());
        mvc.perform(get("/api/conversations")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/accounts")).andExpect(status().isUnauthorized());
    }

    @Test
    void onlyAdministratorsReachTheAdminArea() throws Exception {
        given(accounts.findAll()).willReturn(List.of(admin, person));

        mvc.perform(get("/api/admin/accounts").with(user(person))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/accounts").with(user(admin))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(content().string(Matchers.not(Matchers.containsString("hash"))));
    }

    @Test
    void asksBrowsersToStayWithHttpsForThisNameOnly() throws Exception {
        mvc.perform(get("/api/session").secure(true)).andExpect(header().exists("Strict-Transport-Security"))
                .andExpect(header().string("Strict-Transport-Security", Matchers.not(Matchers.containsString("includeSubDomains"))));
        mvc.perform(get("/api/session"))
                .andExpect(header().doesNotExist("Strict-Transport-Security"));
    }

    @Test
    void changesNeedACsrfToken() throws Exception {
        mvc.perform(delete("/api/admin/accounts/{id}", person.id()).with(user(admin)))
                .andExpect(status().isForbidden());
        verify(accounts, never()).delete(any());
    }

    @Test
    void signsInWithTheRightPasswordOnly() throws Exception {
        given(accounts.findByName("person")).willReturn(Optional.of(withPassword(true)));

        mvc.perform(post("/api/login").param("username", "person").param("password", "wrong password").with(csrf()))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/login").param("username", "person").param("password", "right password").with(csrf()))
                .andExpect(status().isNoContent());
    }

    @Test
    void nobodySignsInToAnAccountThatIsOff() throws Exception {
        given(accounts.findByName("person")).willReturn(Optional.of(withPassword(false)));

        mvc.perform(post("/api/login").param("username", "person").param("password", "right password").with(csrf()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void guessingPasswordsStopsAfterFiveTries() throws Exception {
        Account guessed = new Account(UUID.randomUUID(), "guessed", null, passwords.encode("right password"), Role.USER,
                null, true);
        given(accounts.findByName(anyString())).willReturn(Optional.of(guessed));
        given(accounts.find(guessed.id())).willReturn(Optional.of(guessed));
        given(accounts.findByName("nobody")).willReturn(Optional.empty());

        for (String name : List.of("guessed", "nobody")) { // The answers do not tell which name exists.
            for (int i = 0; i < 5; i++) {
                signIn(name, "wrong password").andExpect(status().isUnauthorized());
            }
            signIn(" " + name.toUpperCase() + " ", "right password").andExpect(status().isTooManyRequests())
                    .andExpect(header().exists("Retry-After"))
                    .andExpect(jsonPath("$.detail").value("Too many wrong passwords. Try again in 15 minutes"));
        }

        mvc.perform(put("/api/admin/accounts/{id}", guessed.id()).with(user(admin)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"name": "guessed", "password": "new password", "role": "USER", "active": true}"""))
                .andExpect(status().isOk());
        signIn("guessed", "right password").andExpect(status().isNoContent());
    }

    private ResultActions signIn(String name, String password) throws Exception {
        return mvc.perform(post("/api/login").param("username", name).param("password", password).with(csrf()));
    }

    private Account withPassword(boolean active) {
        return new Account(person.id(), "person", null, passwords.encode("right password"), Role.USER, null, active);
    }

    @Test
    void setupWorksOnlyOnce() throws Exception {
        given(accounts.createFirst(eq("admin"), anyString())).willReturn(true, false);
        String body = """
                {"name": "admin", "password": "long enough"}""";

        mvc.perform(post("/api/setup").contentType(MediaType.APPLICATION_JSON).content(body).with(csrf()))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/setup").contentType(MediaType.APPLICATION_JSON).content(body).with(csrf()))
                .andExpect(status().isConflict());
    }

    @Test
    void administratorsCannotLockThemselvesOut() throws Exception {
        given(accounts.find(admin.id())).willReturn(Optional.of(admin));

        mvc.perform(delete("/api/admin/accounts/{id}", admin.id()).with(user(admin)).with(csrf()))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/admin/accounts/{id}", admin.id()).with(user(admin)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"name": "admin", "role": "USER", "active": true}"""))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/admin/accounts/{id}", admin.id()).with(user(admin)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"name": "admin", "role": "ADMIN", "active": false}"""))
                .andExpect(status().isBadRequest());
        verify(accounts, never()).delete(any());
        verify(accounts, never()).update(any());
    }
}

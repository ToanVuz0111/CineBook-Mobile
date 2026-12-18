package com.cinebook.auth;

import com.cinebook.repository.AccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class AuthApiTests {
    @Autowired WebApplicationContext context;
    @Autowired ObjectMapper mapper;
    @Autowired PasswordEncoder encoder;
    @MockitoBean AccountRepository accounts;
    @MockitoBean DataSource dataSource;
    Connection connection;
    MockMvc mvc;
    static final String REGISTER = """
            {"username":" reader ","password":" pass ","fullName":"Reader","roles":["ADMIN"]}
            """;
    static final String LOGIN = """
            {"username":" reader ","password":" pass "}
            """;

    @BeforeEach
    void setup() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(true);
    }

    @Test
    void registrationCommitsOnlyCustomerAndHashesUnmodifiedPassword() throws Exception {
        when(accounts.insertUser(eq("reader"), anyString(), eq("Reader"), isNull())).thenReturn(7);
        mvc.perform(post("/api/auth/register").with(csrf()).contentType("application/json").content(REGISTER))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.userId").value(7))
                .andExpect(jsonPath("$.username").value("reader")).andExpect(jsonPath("$.roles.length()").value(1))
                .andExpect(jsonPath("$.roles[0]").value("CUSTOMER")).andExpect(jsonPath("$.passwordHash").doesNotExist());
        var hash = ArgumentCaptor.forClass(String.class);
        verify(accounts).insertUser(eq("reader"), hash.capture(), eq("Reader"), isNull());
        assertThat(encoder.matches(" pass ", hash.getValue())).isTrue();
        verify(accounts).assignCustomer(7);
        verify(connection).commit();
    }

    @Test
    void uniqueCollisionReturnsConflict() throws Exception {
        when(accounts.insertUser(anyString(), anyString(), anyString(), isNull()))
                .thenThrow(new DuplicateKeyException("duplicate"));
        mvc.perform(post("/api/auth/register").with(csrf()).contentType("application/json").content(REGISTER))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("USERNAME_ALREADY_EXISTS"));
        verify(accounts, never()).assignCustomer(anyInt());
        verify(connection).rollback();
    }

    @Test
    void roleInsertFailureRollsBackTheTransaction() throws Exception {
        when(accounts.insertUser(anyString(), anyString(), anyString(), isNull())).thenReturn(7);
        doThrow(new DataIntegrityViolationException("missing seed")).when(accounts).assignCustomer(7);
        mvc.perform(post("/api/auth/register").with(csrf()).contentType("application/json").content(REGISTER))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
        verify(connection).rollback();
        verify(connection, never()).commit();
    }

    @Test
    void rejectsInvalidRegistrationBeforeWriting() throws Exception {
        for (String body : List.of("{}", REGISTER.replace(" pass ", "é".repeat(37)))) {
            mvc.perform(post("/api/auth/register").with(csrf()).contentType("application/json").content(body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        verifyNoInteractions(accounts);
    }

    private CineBookPrincipal account(boolean active, String password) {
        return new CineBookPrincipal(7, "reader", encoder.encode(password), active, List.of(Role.CUSTOMER));
    }

    @Test
    void loginRejectsUnknownWrongPasswordAndDisabledAccounts() throws Exception {
        when(accounts.loadUserByUsername("reader")).thenThrow(new UsernameNotFoundException("missing"))
                .thenReturn(account(true, "different"), account(false, " pass "));
        for (int http : List.of(401, 401, 403)) {
            mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json").content(LOGIN))
                    .andExpect(status().is(http))
                    .andExpect(jsonPath("$.code").value(http == 401 ? "INVALID_CREDENTIALS" : "ACCESS_DENIED"));
        }
    }

    private MockHttpSession login() throws Exception {
        when(accounts.loadUserByUsername("reader")).thenReturn(account(true, " pass "));
        when(accounts.isActive(7)).thenReturn(true);
        var result = mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json").content(LOGIN))
                .andExpect(status().isOk()).andExpect(jsonPath("$.roles[0]").value("CUSTOMER")).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    @Test
    void currentUserAndLogoutFollowSessionLifetime() throws Exception {
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        var session = login();
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(7)).andExpect(jsonPath("$.username").value("reader"));
        var result = mvc.perform(get("/api/auth/csrf").session(session)).andReturn();
        var token = mapper.readTree(result.getResponse().getContentAsString()).get("token").asString();
        String oldId = session.getId();
        mvc.perform(post("/api/auth/logout").session(session).header("X-CSRF-TOKEN", token))
                .andExpect(status().isNoContent()).andExpect(content().string(""))
                .andExpect(cookie().maxAge("JSESSIONID", 0));
        assertThat(session.isInvalid()).isTrue();
        mvc.perform(get("/api/auth/me").cookie(new jakarta.servlet.http.Cookie("JSESSIONID", oldId)))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/login").header("X-CSRF-TOKEN", token))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andExpect(jsonPath("$.token").isNotEmpty());
    }

    @Test
    void disabilityRevokesExistingSessionOnAnotherProtectedRoute() throws Exception {
        var session = login();
        when(accounts.isActive(7)).thenReturn(false);
        mvc.perform(get("/api/bookings/me").session(session)).andExpect(status().isUnauthorized());
        assertThat(session.isInvalid()).isTrue();
    }
}

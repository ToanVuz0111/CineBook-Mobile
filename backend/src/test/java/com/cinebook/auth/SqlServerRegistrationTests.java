package com.cinebook.auth;

import com.cinebook.repository.AccountRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "CINEBOOK_SQL_TESTS", matches = "true")
class SqlServerRegistrationTests {
    @Autowired RegistrationService registration;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @MockitoSpyBean AccountRepository accounts;

    private AuthDtos.RegisterRequest input(String name) {
        return new AuthDtos.RegisterRequest(name, " integration credential ", "SQL test", null);
    }

    @Test
    void caseInsensitiveConcurrentRegistrationsProduceOneCustomer() throws Exception {
        String name = "tv1-" + UUID.randomUUID();
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(attempt(name, start));
            var second = pool.submit(attempt(name.toUpperCase(Locale.ROOT), start));
            start.countDown();
            assertThat(List.of(first.get(), second.get())).containsExactlyInAnyOrder("created", "duplicate");
            var account = accounts.loadUserByUsername(name);
            assertThat(account.roles()).containsExactly(Role.CUSTOMER);
            assertThat(encoder.matches(input(name).password(), account.getPassword())).isTrue();
        } finally {
            jdbc.update("""
                    DELETE FROM dbo.UserRoles WHERE UserId IN
                    (SELECT UserId FROM dbo.Users WHERE Username = ?)
                    """, name);
            jdbc.update("DELETE FROM dbo.Users WHERE Username = ?", name);
        }
    }

    private Callable<String> attempt(String name, CountDownLatch start) {
        return () -> {
            start.await();
            try {
                registration.register(input(name));
                return "created";
            } catch (AuthErrors.UsernameAlreadyExists duplicate) {
                return "duplicate";
            }
        };
    }

    @Test
    void roleAssignmentFailureLeavesNoUserRow() {
        String name = "tv1-" + UUID.randomUUID();
        doThrow(new DataIntegrityViolationException("Injected membership failure")).when(accounts).assignCustomer(anyInt());
        assertThatThrownBy(() -> registration.register(input(name))).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Users WHERE Username = ?", Integer.class, name))
                .isZero();
    }
}

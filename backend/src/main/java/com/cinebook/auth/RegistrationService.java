package com.cinebook.auth;

import com.cinebook.repository.AccountRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class RegistrationService {
    private final AccountRepository accounts;
    private final PasswordEncoder encoder;

    public RegistrationService(AccountRepository accounts, PasswordEncoder encoder) {
        this.accounts = accounts;
        this.encoder = encoder;
    }

    @Transactional
    public AuthDtos.RegisterResponse register(AuthDtos.RegisterRequest input) {
        String hash = encoder.encode(input.password());
        int userId;
        try {
            // The case-insensitive UNIQUE key arbitrates concurrent registrations.
            userId = accounts.insertUser(input.username(), hash, input.fullName(), input.email());
        } catch (DuplicateKeyException ex) {
            throw new AuthErrors.UsernameAlreadyExists();
        }
        accounts.assignCustomer(userId);
        return new AuthDtos.RegisterResponse(userId, input.username(), input.fullName(), List.of(Role.CUSTOMER));
    }
}

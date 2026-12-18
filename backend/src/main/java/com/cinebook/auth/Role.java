package com.cinebook.auth;

import org.springframework.security.core.authority.SimpleGrantedAuthority;

public enum Role {
    ADMIN, STAFF, CUSTOMER;

    public SimpleGrantedAuthority authority() {
        return new SimpleGrantedAuthority("ROLE_" + name());
    }
}

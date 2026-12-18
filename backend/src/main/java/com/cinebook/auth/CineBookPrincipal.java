package com.cinebook.auth;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.security.core.userdetails.User;

import java.util.List;

@JsonIgnoreProperties("password")
public final class CineBookPrincipal extends User {
    private final int userId;
    private final List<Role> roles;

    public CineBookPrincipal(int userId, String username, String passwordHash,
                             boolean active, List<Role> roles) {
        super(username, passwordHash, active, true, true, true,
                roles.stream().map(Role::authority).toList());
        this.userId = userId;
        this.roles = List.copyOf(roles);
    }

    public int userId() {
        return userId;
    }

    public List<Role> roles() {
        return roles;
    }

    public AuthDtos.Identity identity() {
        return new AuthDtos.Identity(userId, getUsername(), roles);
    }
}

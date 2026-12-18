package com.cinebook.repository;

import com.cinebook.auth.CineBookPrincipal;
import com.cinebook.auth.Role;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;

@Repository
public class AccountRepository implements UserDetailsService {
    private final JdbcTemplate jdbc;

    public AccountRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean isActive(int userId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Users WHERE UserId = ? AND IsActive = 1",
                Integer.class, userId) == 1;
    }

    public int insertUser(String username, String passwordHash, String fullName, String email) {
        return jdbc.queryForObject("""
                INSERT INTO dbo.Users (Username, PasswordHash, FullName, Email)
                OUTPUT INSERTED.UserId VALUES (?, ?, ?, ?)
                """, Integer.class, username, passwordHash, fullName, email);
    }

    public void assignCustomer(int userId) {
        int count = jdbc.update("""
                INSERT INTO dbo.UserRoles (UserId, RoleId)
                SELECT ?, RoleId FROM dbo.Roles WHERE RoleCode = 'CUSTOMER'
                """, userId);
        if (count != 1) {
            throw new DataIntegrityViolationException("Missing CUSTOMER role.");
        }
    }

    @Override
    public CineBookPrincipal loadUserByUsername(String username) {
        return jdbc.query("""
                SELECT u.UserId, u.Username, u.PasswordHash, u.IsActive, r.RoleCode
                FROM dbo.Users u
                JOIN dbo.UserRoles ur ON ur.UserId = u.UserId
                JOIN dbo.Roles r ON r.RoleId = ur.RoleId
                WHERE u.Username = ?
                ORDER BY r.RoleCode
                """, rows -> {
            if (!rows.next()) {
                throw new UsernameNotFoundException("Invalid credentials.");
            }
            int id = rows.getInt("UserId");
            String name = rows.getString("Username");
            String hash = rows.getString("PasswordHash");
            boolean active = rows.getBoolean("IsActive");
            List<Role> roles = new ArrayList<>();
            do {
                roles.add(Role.valueOf(rows.getString("RoleCode")));
            } while (rows.next());
            return new CineBookPrincipal(id, name, hash, active, roles);
        }, username);
    }
}

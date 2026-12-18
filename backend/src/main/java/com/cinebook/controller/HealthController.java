package com.cinebook.controller;

import com.cinebook.service.HealthService;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/health")
public class HealthController {

    private final HealthService healthService;

    public HealthController(HealthService healthService) {
        this.healthService = healthService;
    }

    @GetMapping
    public Map<String, Object> health() {
        return Map.of(
                "application", "CineBook",
                "status", "UP"
        );
    }

    @GetMapping("/database")
    public ResponseEntity<Map<String, Object>> databaseHealth() {
        try {
            return ResponseEntity.ok(
                    healthService.checkDatabase()
            );
        } catch (DataAccessException e) {
            return ResponseEntity.status(503).body(
                    Map.of(
                            "status", "DOWN",
                            "connected", false
                    )
            );
        }
    }
}
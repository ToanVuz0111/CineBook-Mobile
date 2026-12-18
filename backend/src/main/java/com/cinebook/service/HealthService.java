package com.cinebook.service;

import com.cinebook.repository.HealthRepository;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class HealthService {

    private final HealthRepository healthRepository;

    public HealthService(HealthRepository healthRepository) {
        this.healthRepository = healthRepository;
    }

    public Map<String, Object> checkDatabase() {

        Integer result = healthRepository.checkConnection();
        String databaseName = healthRepository.getDatabaseName();

        return Map.of(
                "status", "UP",
                "database", databaseName,
                "connected", Integer.valueOf(1).equals(result)
        );
    }
}
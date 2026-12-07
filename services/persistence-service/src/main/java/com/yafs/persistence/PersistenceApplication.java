package com.yafs.persistence;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Configures and starts the persistence service.
 */
@SpringBootApplication
public class PersistenceApplication {

    /**
     * Creates the Spring Boot application configuration.
     */
    public PersistenceApplication() {
    }

    /**
     * Starts the service and migrates and validates its database schema during initialization.
     *
     * @param args command-line arguments passed to Spring Boot
     */
    public static void main(String[] args) {
        SpringApplication.run(PersistenceApplication.class, args);
    }
}

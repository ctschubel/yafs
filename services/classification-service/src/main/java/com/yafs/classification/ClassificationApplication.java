package com.yafs.classification;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Starts the Spring Boot application for rule-based transaction classification. */
@SpringBootApplication
public class ClassificationApplication {
    /**
     * Runs the classification service.
     *
     * @param args Spring Boot command-line arguments
     */
    public static void main(String[] args) {
        SpringApplication.run(ClassificationApplication.class, args);
    }
}

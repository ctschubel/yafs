package com.yafs.classification.config;

import com.yafs.classification.domain.RuleSetCompiler;
import com.yafs.classification.domain.impl.RuleSetCompilerImpl;
import com.yafs.classification.repository.RuleSetStore;
import com.yafs.classification.repository.impl.InMemoryRuleSetStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Wires rule compilation and supplies the in-memory store when memory storage is selected or no store is specified.
 */
@Configuration(proxyBeanMethods = false)
public class RuleSetConfiguration {
    /**
     * Creates the compiler used to validate and prepare classification rules.
     *
     * @return the service's rule compiler
     */
    @Bean
    public RuleSetCompiler ruleSetCompiler() {
        return new RuleSetCompilerImpl();
    }

    /**
     * Initializes the in-memory store from the configured startup file or the bundled catalog.
     *
     * @param compiler compiler that validates the configuration before activation
     * @param environment source of the startup file settings
     * @return the store containing the initial validated snapshot
     * @throws IllegalStateException if the startup configuration cannot be loaded
     */
    @Bean
    @ConditionalOnProperty(name = "yafs.classification.store", havingValue = "memory", matchIfMissing = true)
    public RuleSetStore ruleSetStore(RuleSetCompiler compiler, Environment environment) {
        String file = environment.getProperty("yafs.classification.config-file",
                environment.getProperty("YAFS_CLASSIFICATION_CONFIG_FILE"));
        try (InputStream input = file == null ? new ClassPathResource("classification-default.json").getInputStream()
                : Files.newInputStream(Path.of(file))) {
            return new InMemoryRuleSetStore(compiler.read(input));
        } catch (IOException | IllegalArgumentException e) {
            throw new IllegalStateException("Could not load the initial classification configuration", e);
        }
    }
}

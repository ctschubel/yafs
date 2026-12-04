package com.yafs.classification.config;

import com.yafs.classification.domain.RuleSetCompiler;
import com.yafs.classification.domain.impl.RuleSetCompilerImpl;
import com.yafs.classification.repository.RuleSetStore;
import com.yafs.classification.repository.impl.InMemoryRuleSetStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

@Configuration(proxyBeanMethods = false)
public class RuleSetConfiguration {
    @Bean
    public RuleSetCompiler ruleSetCompiler() {
        return new RuleSetCompilerImpl();
    }

    @Bean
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

package com.yafs.classification.config;

import com.yafs.classification.domain.PreparedRuleSet;
import com.yafs.classification.domain.RuleSetCompiler;
import com.yafs.classification.domain.impl.RuleSetCompilerImpl;
import com.yafs.classification.model.ClassificationConfig;
import com.yafs.classification.model.ConfigValidationException;
import com.yafs.classification.repository.RuleSetStore;
import com.yafs.classification.repository.impl.InMemoryRuleSetStore;
import com.yafs.classification.model.ClassificationConfig.Category;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Checks how the rule configuration is initialized and reloaded at service startup. */
class RuleSetConfigurationTest {
    private static final Category FALLBACK = new Category("uncategorized", "Sonstiges", "active");
    private final RuleSetCompiler compiler = new RuleSetCompilerImpl();
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(RuleSetConfiguration.class);

    @TempDir
    private Path configDirectory;

    /** Verifies that the bundled configuration is used when no startup file is configured. */
    @Test
    void loadsBundledConfigurationByDefault() {
        contextRunner.run(context -> {
            var config = context.getBean(RuleSetStore.class).current().config();
            assertThat(config.categories()).hasSize(9);
            assertThat(config.rules()).hasSize(17);
            assertThat(config.aliases()).hasSize(3);
        });
    }

    /** Verifies that an alternative store can start without reading the in-memory startup file. */
    @Test
    void usesTheSelectedStoreWithoutLoadingTheInMemoryFile() {
        PreparedRuleSet snapshot = compiler.compile(new ClassificationConfig(List.of(FALLBACK), List.of(), List.of()));
        RuleSetStore suppliedStore = new InMemoryRuleSetStore(snapshot);
        Path missingFile = configDirectory.resolve("missing.json");

        contextRunner.withPropertyValues("yafs.classification.store=postgres",
                        "yafs.classification.config-file=" + missingFile)
                .withBean("suppliedRuleSetStore", RuleSetStore.class, () -> suppliedStore)
                .run(context -> {
                    assertThat(context).hasSingleBean(RuleSetStore.class).hasSingleBean(RuleSetCompiler.class);
                    assertThat(context.getBean(RuleSetStore.class)).isSameAs(suppliedStore);
                });
    }

    /** Verifies that a new application context reloads the configured startup file. */
    @Test
    void reloadsTheConfiguredFileOnRestart() throws IOException {
        PreparedRuleSet config = compiler.compile(new ClassificationConfig(List.of(FALLBACK), List.of(), List.of()));
        Path file = Files.write(configDirectory.resolve("rules.json"), config.canonicalJson());
        var overridden = contextRunner.withPropertyValues("yafs.classification.store=memory",
                "YAFS_CLASSIFICATION_CONFIG_FILE=" + file);

        overridden.run(context -> {
            var store = context.getBean(RuleSetStore.class);
            assertThat(store.current().version()).isEqualTo(config.version());

            var edited = compiler.compile(new ClassificationConfig(
                    List.of(FALLBACK, new Category("dining", "Gastronomie", "active")), List.of(), List.of()));
            assertThat(store.replace(config.version(), edited)).isTrue();
            assertThat(store.current().config().categories()).hasSize(2);
        });
        overridden.run(context -> assertThat(context.getBean(RuleSetStore.class).current().version())
                .isEqualTo(config.version()));
    }

    /** Verifies that a missing configured file fails startup. */
    @Test
    void failsToStartWhenTheConfiguredFileIsMissing() {
        Path file = configDirectory.resolve("missing.json");
        contextRunner.withPropertyValues("yafs.classification.config-file=" + file)
                .run(context -> assertThat(context.getStartupFailure())
                        .hasRootCauseInstanceOf(java.nio.file.NoSuchFileException.class));
    }

    /** Verifies that invalid configuration content fails startup. */
    @Test
    void failsToStartWhenTheConfiguredFileIsInvalid() throws IOException {
        Path file = Files.writeString(configDirectory.resolve("invalid.json"),
                """
                {"categories":[],"rules":[],"aliases":[]}
                """);
        contextRunner.withPropertyValues("yafs.classification.config-file=" + file)
                .run(context -> assertThat(context.getStartupFailure())
                        .hasRootCauseInstanceOf(ConfigValidationException.class));
    }

    /** Checks that omitted rule conditions are optional and explicit JSON null conditions are rejected. */
    @ParameterizedTest
    @CsvSource({
            "counterpartyEquals, purposeContainsPhrase",
            "purposeContainsPhrase, counterpartyEquals",
            "amountDirection, counterpartyEquals"
    })
    void failsToStartWhenAnOptionalRuleConditionIsExplicitlyNull(String nullCondition, String textCondition)
            throws IOException {
        String config = """
                {
                  "categories": [{"id":"uncategorized","displayName":"Sonstiges","status":"active"}],
                  "rules": [{
                    "id":"example","categoryId":"uncategorized","priority":1,"%s":"Beispiel","%s":null
                  }],
                  "aliases": []
                }
                """.formatted(textCondition, nullCondition);
        Path file = Files.writeString(configDirectory.resolve("null-condition.json"), config);

        contextRunner.withPropertyValues("yafs.classification.config-file=" + file)
                .run(context -> assertThat(context.getStartupFailure())
                        .hasRootCauseInstanceOf(ConfigValidationException.class)
                        .hasRootCauseMessage("Rule " + nullCondition + " must be a string when supplied"));
    }
}

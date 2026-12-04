package com.yafs.classification.repository.impl;

import com.yafs.classification.domain.PreparedRuleSet;
import com.yafs.classification.domain.RuleSetCompiler;
import com.yafs.classification.domain.impl.RuleSetCompilerImpl;
import com.yafs.classification.model.ClassificationConfig;
import com.yafs.classification.model.ConfigValidationException;
import com.yafs.classification.model.ClassificationConfig.Category;
import com.yafs.classification.model.ClassificationConfig.Rule;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/** Checks snapshot replacement, retention of category identifiers, and atomic concurrent updates. */
class RuleSetStoreTest {
    private static final Category FALLBACK = new Category("uncategorized", "Nicht kategorisiert", "active");
    private static final Category DINING = new Category("dining", "Gastronomie", "active");
    private final RuleSetCompiler compiler = new RuleSetCompilerImpl();

    /** Verifies that readers holding the previous snapshot can finish after a replacement. */
    @Test
    void replacesTheFullSnapshotAndKeepsOlderReadsUsable() {
        PreparedRuleSet initial = prepared("initial", List.of());
        var store = new InMemoryRuleSetStore(initial);
        PreparedRuleSet earlierRead = store.current();
        var rule = new Rule("new-rule", "dining", 3, "Bistro", null, null);
        PreparedRuleSet next = prepared("next", List.of(rule));

        assertThat(store.replace(initial.version(), next)).isTrue();
        assertThat(store.replace(initial.version(), initial)).isFalse();
        assertThat(store.current()).isSameAs(next);
        assertThat(earlierRead.classify("Bistro", null, BigDecimal.TEN).categoryId()).isEqualTo("uncategorized");
        assertThat(store.current().classify("Bistro", null, BigDecimal.TEN).categoryId()).isEqualTo("dining");
        assertThat(store.replace(next.version(), prepared("next", List.of(rule)))).isTrue();
    }

    /** Verifies that a replacement cannot remove currently reserved category IDs. */
    @Test
    void keepsCurrentCategoryIdsReservedDuringReplacement() {
        PreparedRuleSet initial = compiler.compile(new ClassificationConfig(
                List.of(FALLBACK, new Category("old", "Historisch", "retired")), List.of(), List.of()));
        var store = new InMemoryRuleSetStore(initial);
        PreparedRuleSet replacement = prepared("next", List.of());

        assertThatExceptionOfType(ConfigValidationException.class)
                .isThrownBy(() -> store.replace(initial.version(), replacement))
                .satisfies(error -> assertThat(error.conflict()).isTrue());
        assertThat(store.current()).isSameAs(initial);
    }

    /** Verifies atomic version checking for concurrent writes. */
    @Test
    void onlyOneConcurrentWriteWithTheSameVersionSucceeds() throws Exception {
        PreparedRuleSet initial = prepared("initial", List.of());
        var store = new InMemoryRuleSetStore(initial);
        PreparedRuleSet first = prepared("first", List.of());
        PreparedRuleSet second = prepared("second", List.of());
        var start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var firstWrite = executor.submit(() -> {
                start.await();
                return store.replace(initial.version(), first);
            });
            var secondWrite = executor.submit(() -> {
                start.await();
                return store.replace(initial.version(), second);
            });
            start.countDown();

            boolean firstSucceeded = firstWrite.get(5, TimeUnit.SECONDS);
            assertThat(secondWrite.get(5, TimeUnit.SECONDS)).isNotEqualTo(firstSucceeded);
            assertThat(store.current()).isSameAs(firstSucceeded ? first : second);
        } finally {
            executor.shutdownNow();
        }
    }

    /** Creates a valid prepared configuration from the supplied category name and rules. */
    private PreparedRuleSet prepared(String name, List<Rule> rules) {
        return compiler.compile(new ClassificationConfig(
                List.of(FALLBACK, new Category(DINING.id(), name, DINING.status())), rules, List.of()));
    }
}

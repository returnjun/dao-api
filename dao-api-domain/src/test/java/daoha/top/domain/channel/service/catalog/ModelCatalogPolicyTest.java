package daoha.top.domain.channel.service.catalog;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static daoha.top.domain.channel.service.catalog.ModelCatalogPolicy.*;
import static org.junit.jupiter.api.Assertions.*;

class ModelCatalogPolicyTest {
    private static final long START = 1_760_000_000_000L;
    private static final List<List<String>> CATALOG = List.of(List.of("gpt-6-luna", "gpt-5.4-mini"));

    @Test
    void discoversNewIdsImmediatelyWithoutRemovingExistingOnes() {
        var plan = reconcile(List.of("gpt-4o", "gpt-6-luna"), Map.of(), CATALOG, Map.of(), Set.of(), START);
        assertEquals(List.of("gpt-4o", "gpt-6-luna", "gpt-5.4-mini"), plan.models());
        assertEquals(1, plan.added());
        assertEquals(0, plan.removed());
        assertEquals(Map.of("gpt-4o", START), plan.missingSince());
    }

    @Test
    void removesOnlyAfterThirtyFullDaysAndAConfirmingCatalog() {
        var original = List.of("gpt-4o", "gpt-6-luna");
        var onBoundary = reconcile(original, Map.of(), CATALOG, Map.of("gpt-4o", START), Set.of(),
                START + Duration.ofDays(30).toMillis());
        assertTrue(onBoundary.models().contains("gpt-4o"));
        var after = reconcile(onBoundary.models(), Map.of(), CATALOG, onBoundary.missingSince(), Set.of(),
                START + GRACE_MS + 1);
        assertEquals(CATALOG.get(0), after.models());
        assertEquals(1, after.removed());
        assertTrue(after.missingSince().isEmpty());
    }

    @Test
    void successfulCallsAndReturnedModelsResetMissingTime() {
        var original = List.of("gpt-4o", "gpt-6-luna");
        var plan = reconcile(original, Map.of(), CATALOG, Map.of("gpt-4o", START, "gpt-6-luna", START),
                Set.of("gpt-4o"), START + GRACE_MS + 1);
        assertTrue(plan.missingSince().isEmpty());
        assertEquals(0, plan.removed());
        assertEquals(START + GRACE_MS + 2, reconcile(plan.models(), Map.of(), CATALOG,
                plan.missingSince(), Set.of(), START + GRACE_MS + 2).missingSince().get("gpt-4o"));
    }

    @Test
    void protectsAliasesAndOnlyAddsSharedPoolModels() {
        var plan = reconcile(List.of("fast", "gpt-4o", "gpt-6-luna"), Map.of("fast", "gpt-4o"),
                List.of(CATALOG.get(0), List.of("gpt-5.4-mini", "gpt-5.5")),
                Map.of("fast", START, "gpt-4o", START, "gpt-6-luna", START), Set.of(), START + GRACE_MS + 1);
        assertEquals(List.of("fast", "gpt-4o", "gpt-6-luna", "gpt-5.4-mini"), plan.models());
        assertTrue(plan.missingSince().isEmpty());
    }

    @Test
    void emptyOrPartialCatalogCannotProduceWildcard() {
        assertThrows(IllegalArgumentException.class, () -> reconcile(List.of("gpt-4o"), Map.of(),
                List.of(CATALOG.get(0), List.of()), Map.of(), Set.of(), START));
        assertThrows(IllegalStateException.class, () -> reconcile(List.of("gpt-4o"), Map.of(),
                List.of(List.of("gpt-5.4"), List.of("gpt-6-luna")), Map.of("gpt-4o", START),
                Set.of(), START + GRACE_MS + 1));
    }
}

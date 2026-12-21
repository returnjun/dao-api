package daoha.top.domain.channel.service.catalog;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class ModelSelectionTest {
    @Test
    void preservesChoicesAcrossCatalogChangesAndRotation() {
        var selected = List.of("a");
        var skipped = ModelCatalogPolicy.excludedFrom(List.of("a", "b"), selected);
        assertEquals(List.of("b"), skipped);
        var plan = ModelCatalogPolicy.reconcile(selected, Map.of(), List.of(
                List.of("a","b","c","d"), List.of("a","b","c")), Map.of(), Set.of(), 1L, Set.copyOf(skipped));
        assertEquals(List.of("a", "c"), plan.models());
        assertEquals(1, plan.added());
    }

    @Test
    void selectionCannotCreateAWildcardOrInventModels() {
        assertThrows(IllegalArgumentException.class, () -> ModelCatalogPolicy.excludedFrom(List.of("x"), List.of()));
        assertThrows(IllegalArgumentException.class, () -> ModelCatalogPolicy.excludedFrom(List.of("x"), List.of("other")));
        assertThrows(IllegalStateException.class, () -> ModelCatalogPolicy.reconcile(List.of("old"), Map.of(),
                List.of(List.of("new")), Map.of("old", 1L), Set.of(), ModelCatalogPolicy.GRACE_MS + 2, Set.of("new")));
    }
}

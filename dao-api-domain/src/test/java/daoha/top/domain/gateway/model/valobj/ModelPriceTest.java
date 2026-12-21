package daoha.top.domain.gateway.model.valobj;

import daoha.top.domain.gateway.service.billing.BillingService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ModelPriceTest {
    @Test
    void pricesInputAndOutputSeparatelyWithoutRoundingToCents() {
        ModelPrice price = new ModelPrice("model-a", new BigDecimal("0.100001"), new BigDecimal("2.500002"),
                100_000, 1_000);

        assertEquals(new BigDecimal("0.000002700004"), price.cost(2, 1));
        assertEquals(new BigDecimal("0.012500102000"), price.cost(100_000, 1_000));
    }

    @Test
    void rejectsValuesTheDatabaseCannotStoreExactly() {
        assertThrows(IllegalArgumentException.class, () -> new ModelPrice(
                "model-a", new BigDecimal("0.0000001"), BigDecimal.ZERO, 100, 100));
        assertThrows(IllegalArgumentException.class, () -> BillingService.validateBudget(new BigDecimal("-0.01")));
        assertThrows(IllegalArgumentException.class, () -> BillingService.validateBudget(new BigDecimal("1e-13")));
    }
}

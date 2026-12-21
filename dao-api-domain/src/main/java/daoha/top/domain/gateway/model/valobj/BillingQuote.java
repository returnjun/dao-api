package daoha.top.domain.gateway.model.valobj;

import java.math.BigDecimal;

/** 路由重试使用同一份价格快照，每次实际尝试单独预扣。 */
public record BillingQuote(String apiKeyId, ModelPrice price, BigDecimal reservedUsd, boolean inputOnly) {
    public boolean limited() {
        return reservedUsd != null;
    }
}

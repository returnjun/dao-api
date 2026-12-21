package daoha.top.domain.gateway.adapter.repository;

import daoha.top.domain.gateway.model.valobj.ModelPrice;

import java.math.BigDecimal;
import java.util.List;

public interface IBillingRepository {
    ModelPrice getModelPrice(String model);
    List<ModelPrice> listModelPrices();
    void saveModelPrice(ModelPrice price);

    /** 比较当前余额并预扣，必须由数据库原子执行。 */
    boolean reserve(String apiKeyId, BigDecimal amount);

    /** 结算差额，负数表示退回预扣款。 */
    void adjustSpend(String apiKeyId, BigDecimal delta);
}

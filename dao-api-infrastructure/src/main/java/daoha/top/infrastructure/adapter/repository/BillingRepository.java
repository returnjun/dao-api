package daoha.top.infrastructure.adapter.repository;

import daoha.top.domain.gateway.adapter.repository.IBillingRepository;
import daoha.top.domain.gateway.model.valobj.ModelPrice;
import daoha.top.infrastructure.dao.IApiKeyDao;
import daoha.top.infrastructure.dao.IModelPriceDao;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;

@Repository
public class BillingRepository implements IBillingRepository {
    private final IApiKeyDao apiKeys;
    private final IModelPriceDao modelPrices;

    public BillingRepository(IApiKeyDao apiKeys, IModelPriceDao modelPrices) {
        this.apiKeys = apiKeys;
        this.modelPrices = modelPrices;
    }

    @Override
    public ModelPrice getModelPrice(String model) {
        return modelPrices.getModelPrice(model);
    }

    @Override
    public List<ModelPrice> listModelPrices() {
        return modelPrices.listModelPrices();
    }

    @Override
    public void saveModelPrice(ModelPrice price) {
        modelPrices.saveModelPrice(price);
    }

    @Override
    public boolean reserve(String apiKeyId, BigDecimal amount) {
        return apiKeys.reserveUsd(apiKeyId, amount) > 0;
    }

    @Override
    public void adjustSpend(String apiKeyId, BigDecimal delta) {
        apiKeys.adjustSpendUsd(apiKeyId, delta);
    }
}

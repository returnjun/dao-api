package daoha.top.infrastructure.dao;

import daoha.top.domain.gateway.model.valobj.ModelPrice;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface IModelPriceDao {
    ModelPrice getModelPrice(@Param("model") String model);
    List<ModelPrice> listModelPrices();
    int saveModelPrice(ModelPrice price);
}

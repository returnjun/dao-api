package daoha.top.infrastructure.dao;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import daoha.top.infrastructure.dao.po.ApiKeyPO;

import java.math.BigDecimal;
import java.util.List;
/**
 * @author daohaha
 */

@Mapper
public interface IApiKeyDao {
    List<ApiKeyPO> getAllApiKeys();

    ApiKeyPO getApiKeyById(@Param("id") String id);

    ApiKeyPO getApiKeyByKey(@Param("key") String key);

    int insertApiKey(ApiKeyPO apiKey);

    int updateApiKey(ApiKeyPO apiKey);

    int deleteApiKey(@Param("id") String id);

    int incrementQuotaUsed(@Param("id") String id, @Param("delta") long delta);

    int reserveUsd(@Param("id") String id, @Param("amount") BigDecimal amount);

    int adjustSpendUsd(@Param("id") String id, @Param("delta") BigDecimal delta);
}

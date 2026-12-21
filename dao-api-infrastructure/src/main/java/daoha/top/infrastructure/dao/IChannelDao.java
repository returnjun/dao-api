package daoha.top.infrastructure.dao;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import daoha.top.infrastructure.dao.po.ChannelPO;

import java.util.List;
/**
 * @author daohaha
 */

@Mapper
public interface IChannelDao {
    List<ChannelPO> getAllChannels();

    ChannelPO getChannel(@Param("id") String id);

    ChannelPO lockChannel(@Param("id") String id);
    String syncState(@Param("id") String id);
    List<String> successfulUpstreamModels(@Param("id") String id, @Param("since") String since);
    int saveSync(@Param("id") String id, @Param("state") String state,
                 @Param("models") String models, @Param("updatedAt") String updatedAt);

    List<ChannelPO> getEnabledChannels();
    List<ChannelPO> getEnabledModelConfigurations();

    int insertChannel(ChannelPO channel);

    int updateChannel(ChannelPO channel);

    int deleteChannel(@Param("id") String id);

    int updateTestResult(@Param("id") String id,
                         @Param("lastTestAt") String lastTestAt,
                         @Param("lastTestOk") Integer lastTestOk);

    /** 切换渠道状态 */
    int toggleStatus(@Param("id") String id, @Param("status") Integer status);

    /** 渠道使用统计 */
    List<java.util.Map<String, Object>> getChannelStats();

    /** API Key 使用统计 */
    List<java.util.Map<String, Object>> getApiKeyStats();
}

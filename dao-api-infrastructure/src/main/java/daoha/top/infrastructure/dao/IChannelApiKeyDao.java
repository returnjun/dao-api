package daoha.top.infrastructure.dao;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import daoha.top.infrastructure.dao.po.ChannelApiKeyPO;

import java.util.List;

/**
 * 渠道多 Key 池 DAO
 *
 * @author daohaha
 */
@Mapper
public interface IChannelApiKeyDao {

    /**
     * 查询渠道下全部 Key（含停用），按 weight 降序、创建时间升序排列，供管理端展示。
     */
    List<ChannelApiKeyPO> listByChannel(@Param("channelId") String channelId);

    /**
     * 查询渠道下已启用的 Key（status=1），是加权轮换选取可用 Key 的数据来源。
     */
    List<ChannelApiKeyPO> listEnabledByChannel(@Param("channelId") String channelId);

    /**
     * 按主键查单个 Key 记录。
     */
    ChannelApiKeyPO getById(@Param("id") String id);

    /**
     * 新增一条渠道 Key。
     */
    int insert(ChannelApiKeyPO po);

    /**
     * 更新 Key 的名称/密钥/权重/启停状态（不含 channel_id，Key 不允许换渠道）。
     */
    int update(ChannelApiKeyPO po);

    /**
     * 按主键删除单条 Key。
     */
    int delete(@Param("id") String id);

    /**
     * 删除渠道下全部 Key，供删除渠道时级联清理，避免残留孤儿记录。
     */
    int deleteByChannel(@Param("channelId") String channelId);
}

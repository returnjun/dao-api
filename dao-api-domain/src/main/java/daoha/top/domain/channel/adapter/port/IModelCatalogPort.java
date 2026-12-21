package daoha.top.domain.channel.adapter.port;

import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.channel.model.valobj.ModelCatalogException;

import java.util.List;

/** 只读获取当前渠道凭据可见的上游模型，不调用推理接口。 */
public interface IModelCatalogPort {
    record Preview(String baseUrl, List<String> models) {}
    /** 未保存的目标需额外限制网络访问，并返回实际探测到的 API 根路径。 */
    Preview preview(ChannelEntity channel);

    /**
     * 返回完整、非空、按上游顺序去重的模型 ID。
     * @throws ModelCatalogException 失败或无法确认目录完整，调用方应保留已有目录
     */
    List<String> discover(ChannelEntity channel);
}

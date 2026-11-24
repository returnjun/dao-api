package daoha.top.cases.gateway;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import daoha.top.api.dto.ModelTestChannelDTO;
import daoha.top.domain.channel.model.entity.ApiKeyEntity;

import java.util.List;
import java.util.Map;

/**
 * 代理转发应用服务契约。
 * <p>
 * 位于应用层（而非 api 层），因其依赖 Servlet 容器类型用于 SSE 流式响应；
 * api 层保持技术中立，仅承载纯业务 DTO 契约。
 *
 * @author daohaha
 */
public interface IProxyService {
    List<String> listModels(ApiKeyEntity apiKey);
    List<ModelTestChannelDTO> listModelTestChannels();
    Object testModel(Map<String, Object> body, ApiKeyEntity apiKey,
                     HttpServletRequest request, HttpServletResponse response);
    Object testChannelModel(String channelId, Map<String, Object> body,
                            HttpServletRequest request, HttpServletResponse response);
    Object forward(String body, HttpServletRequest request, HttpServletResponse response);
    void forwardStream(String body, HttpServletRequest request, HttpServletResponse response);
}

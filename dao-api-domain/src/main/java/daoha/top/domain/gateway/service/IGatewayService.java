package daoha.top.domain.gateway.service;

import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.gateway.model.entity.ProxyRequestEntity;
import daoha.top.domain.gateway.model.entity.ProxyResponseEntity;

import java.util.List;
import java.util.function.Consumer;

/**
 * 网关服务端口：统一收口 LLM 请求的非流式/流式转发。
 * forward 系列存在多个重载，是白名单与流式回调能力的渐进叠加，
 * 新调用方建议直接使用参数最全的版本。
 *
 * @author daohaha
 */
public interface IGatewayService {
    /** 不带渠道约束的转发，等价于 allowedChannels 为 null */
    ProxyResponseEntity forward(ProxyRequestEntity request);

    /**
     * 带渠道白名单的路由转发（API Key 授权域约束）。
     *
     * @param allowedChannels 允许使用的渠道 ID 白名单；null/空表示不限制
     */
    ProxyResponseEntity forward(ProxyRequestEntity request, List<String> allowedChannels);

    /** 管理台模型测试使用指定渠道。 */
    ProxyResponseEntity testChannelModel(ProxyRequestEntity request, ChannelEntity channel);

    /** 不带渠道约束的流式转发 */
    void forwardStream(ProxyRequestEntity request,
                       Consumer<String> onChunk,
                       Consumer<Throwable> onError,
                       Runnable onComplete);

    /** 带渠道白名单的流式转发 */
    void forwardStream(ProxyRequestEntity request,
                       List<String> allowedChannels,
                       Consumer<String> onChunk,
                       Consumer<Throwable> onError,
                       Runnable onComplete);

    /** 流式转发：渠道选定回调（用于日志记录渠道归属与重试标记） */
    void forwardStream(ProxyRequestEntity request,
                       List<String> allowedChannels,
                       Consumer<ProxyResponseEntity> onChannelSelected,
                       Consumer<String> onChunk,
                       Consumer<Throwable> onError,
                       Runnable onComplete);
}

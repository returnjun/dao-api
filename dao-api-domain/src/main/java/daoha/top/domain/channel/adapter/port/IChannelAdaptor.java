package daoha.top.domain.channel.adapter.port;

import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.gateway.model.entity.ProxyRequestEntity;
import daoha.top.domain.gateway.model.entity.ProxyResponseEntity;
import java.util.function.Consumer;

/**
 * @author daohaha
 */
public interface IChannelAdaptor {
    String getType();
    ProxyResponseEntity forward(ChannelEntity channel, ProxyRequestEntity request);
    void forwardStream(ChannelEntity channel, ProxyRequestEntity request, Consumer<String> onChunk, Consumer<Throwable> onError, Runnable onComplete);
    boolean test(ChannelEntity channel);
}

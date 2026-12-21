package daoha.top.cases.channel;

import daoha.top.api.dto.ModelCapabilityDTO;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.gateway.model.valobj.ModelCapability;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 预览和按渠道测试都按映射后的实际模型归类。 */
public final class ChannelModelCapabilities {
    private ChannelModelCapabilities() {}

    public static ModelCapabilityDTO infer(ChannelEntity channel, String name) {
        var capability = ModelCapability.infer(channel.getType(), channel.getBaseUrl(), channel.upstreamModel(name));
        return new ModelCapabilityDTO(capability.category(), capability.protocol(), capability.testType(),
                capability.autoTest(), capability.note());
    }

    public static Map<String, ModelCapabilityDTO> describe(ChannelEntity channel, List<String> names) {
        var result = new LinkedHashMap<String, ModelCapabilityDTO>();
        for (String name : names) result.put(name, infer(channel, name));
        return result;
    }
}

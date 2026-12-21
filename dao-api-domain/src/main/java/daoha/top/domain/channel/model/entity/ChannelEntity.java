package daoha.top.domain.channel.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import daoha.top.domain.channel.model.valobj.ChannelTypeVO;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
/**
 * @author daohaha
 */

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChannelEntity {
    private String id;
    private String name;
    private ChannelTypeVO type;    // 渠道类型（值对象，消除裸 String）
    private String baseUrl;
    @lombok.ToString.Exclude
    private String apiKey;
    private List<String> models;
    private Integer status;       // 1=enabled, 0=disabled
    private Integer priority;     // higher = first
    private Integer weight;       // within same priority group
    @lombok.ToString.Exclude
    private Map<String, Object> config;
    private Map<String, String> modelMapping;
    private String lastTestAt;
    private Integer lastTestOk;
    private String createdAt;
    private String updatedAt;

    /** 模型列表留空表示不限制；别名按对外请求名进行授权。 */
    public boolean supportsModel(String model) {
        return models == null || models.isEmpty() || models.contains(model)
                || (modelMapping != null && modelMapping.containsKey(model));
    }

    public String upstreamModel(String model) {
        String mapped = modelMapping == null ? null : modelMapping.get(model);
        return mapped == null ? model : mapped;
    }

    /** 渠道可枚举的模型名和别名，保留配置顺序。 */
    public List<String> configuredModelNames() {
        Set<String> names = new LinkedHashSet<>();
        if (models != null) {
            names.addAll(models);
        }
        if (modelMapping != null) {
            names.addAll(modelMapping.keySet());
        }
        return names.stream().filter(name -> name != null && !name.isBlank()).toList();
    }
}

package daoha.top.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;
/**
 * @author daohaha
 */

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChannelDTO {
    private String id;
    private String name;
    private String type;
    private String baseUrl;
    @lombok.ToString.Exclude
    private String apiKey;
    private List<String> models;
    @com.fasterxml.jackson.annotation.JsonProperty(access = com.fasterxml.jackson.annotation.JsonProperty.Access.WRITE_ONLY)
    private List<String> originalModels;
    /** 检测时的完整目录，保存时与勾选项做差集，避免同步重新引入已排除模型。 */
    @com.fasterxml.jackson.annotation.JsonProperty(access = com.fasterxml.jackson.annotation.JsonProperty.Access.WRITE_ONLY)
    private List<String> discoveredModels;
    private Integer status;
    private Integer priority;
    private Integer weight;
    @lombok.ToString.Exclude
    private Map<String, Object> config;
    private Map<String, String> modelMapping;
    private String lastTestAt;
    private Integer lastTestOk;
    private String createdAt;
    private String updatedAt;
}

package daoha.top.infrastructure.dao.po;

import lombok.Data;
/**
 * @author daohaha
 */

@Data
public class ChannelPO {
    private String id;
    private String name;
    private String type;
    private String baseUrl;
    @lombok.ToString.Exclude
    private String apiKey;
    private String models;        // JSON string
    private Integer status;
    private Integer priority;
    private Integer weight;
    @lombok.ToString.Exclude
    private String config;        // JSON string
    private String modelMapping;  // JSON string
    private String lastTestAt;
    private Integer lastTestOk;
    private String createdAt;
    private String updatedAt;
}

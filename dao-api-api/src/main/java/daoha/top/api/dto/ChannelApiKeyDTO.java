package daoha.top.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 渠道多 Key 池条目 DTO
 *
 * @author daohaha
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChannelApiKeyDTO {
    private String id;
    /** 所属渠道 ID */
    private String channelId;
    /** 人工备注名 */
    private String name;
    /** 上游 Key；导出等场景下可能为掩码形式 */
    @lombok.ToString.Exclude
    private String apiKey;
    /** 轮换权重，默认 1，越大被调度选中概率越高 */
    private Integer weight;
    /** 1=启用，0=停用（停用后不参与轮换） */
    private Integer status;
    private String createdAt;
    private String updatedAt;
}

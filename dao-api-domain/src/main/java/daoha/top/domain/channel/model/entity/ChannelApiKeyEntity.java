package daoha.top.domain.channel.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 渠道多 Key 池条目 —— 对齐 Rust 版 ChannelApiKey 实体。
 * 一个渠道可配置多个上游 Key，按 weight 加权轮换，支持独立启停。
 *
 * @author daohaha
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChannelApiKeyEntity {
    private String id;
    /** 所属渠道 ID，一个渠道下可挂多条 Key */
    private String channelId;
    /** 人工备注名，便于区分同一渠道下的不同账号 */
    private String name;
    /** 上游真实 Key（调度时按权重轮换注入请求，与渠道主 Key 互备） */
    @lombok.ToString.Exclude
    private String apiKey;
    private Integer weight;    // 轮换权重，默认 1
    private Integer status;    // 1=enabled, 0=disabled
    private String createdAt;
    private String updatedAt;
}

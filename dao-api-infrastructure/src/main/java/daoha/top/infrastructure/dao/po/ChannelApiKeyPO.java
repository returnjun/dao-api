package daoha.top.infrastructure.dao.po;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 渠道多 Key 池 PO，对应表 channel_api_keys。
 * <p>
 * 一个上游渠道（channel）可挂载多个 API Key，网关在每次转发时按
 * Key 级 weight（加权随机）与 status（启停）在池内轮换选取，
 * 从而实现单渠道多 Key 的负载分摊与故障隔离（对齐 Rust 版多 Key 池能力）。
 * <p>
 * 字段含义：
 * <ul>
 *   <li>id —— 主键（UUID）</li>
 *   <li>channelId —— 所属渠道 ID，关联 channels.id</li>
 *   <li>name —— Key 名称/备注，便于运维识别</li>
 *   <li>apiKey —— 上游真实 API Key（敏感信息，展示侧需掩码处理）</li>
 *   <li>weight —— 轮换权重，同渠道内加权随机选取的比重，默认 1</li>
 *   <li>status —— 状态：1=启用 0=停用（如探测/调用失败可单 Key 停用而不影响整个渠道）</li>
 *   <li>createdAt / updatedAt —— 创建/更新时间（ISO-8601 字符串，与全库时间存储风格一致）</li>
 * </ul>
 *
 * @author daohaha
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChannelApiKeyPO {
    private String id;
    private String channelId;
    private String name;
    @lombok.ToString.Exclude
    private String apiKey;
    private Integer weight;
    private Integer status;
    private String createdAt;
    private String updatedAt;
}

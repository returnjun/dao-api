package daoha.top.domain.gateway.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 语义缓存设置
 * <p>
 * ttlMinutes/maxEntries 取 0 或负值时表示对应约束不生效（不限时/不限量）。
 *
 * @author daohaha
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SemanticCacheSettings {
    /** 是否启用 */
    private boolean enabled;
    /** 缓存 TTL（分钟） */
    private int ttlMinutes;
    /** 最大缓存条数（超出时清理最旧条目） */
    private int maxEntries;
}

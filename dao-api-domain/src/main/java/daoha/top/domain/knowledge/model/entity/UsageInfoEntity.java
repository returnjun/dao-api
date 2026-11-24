package daoha.top.domain.knowledge.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * @author daohaha
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UsageInfoEntity {

    /** 提示 Token 数 */
    private Long promptTokens;

    /** 补全 Token 数 */
    private Long completionTokens;

    /** 总 Token 数 */
    private Long totalTokens;
}

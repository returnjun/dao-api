package daoha.top.domain.security.model.entity;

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
public class SecurityBuiltinRuleEntity {
    private String id;
    private String category;
    private String ruleId;
    private String name;
    private String description;
    private String severity;
    private String pattern;
    private String action;
    private Integer enabled;
    private String createdAt;
    private String updatedAt;
}

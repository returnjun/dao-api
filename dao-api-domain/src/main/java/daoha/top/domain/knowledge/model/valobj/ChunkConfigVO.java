package daoha.top.domain.knowledge.model.valobj;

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
public class ChunkConfigVO {

    /** 分块大小（字符数），默认 512 */
    @Builder.Default
    private Integer chunkSize = 512;

    /** 分块重叠（字符数），默认 64 */
    @Builder.Default
    private Integer chunkOverlap = 64;
}

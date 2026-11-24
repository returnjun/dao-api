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
public class KbStatsEntity {
    private String kbId;
    private int docCount;
    private int chunkCount;
    private long totalTokens;
    private int conversationCount;
    private String indexStatus;
    private String lastDocName;
    private String lastDocAt;
}

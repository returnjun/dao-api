package daoha.top.api.dto;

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
public class ChatResponseDTO {
    private String id;
    private String object;
    private String model;
    private Object choices;
    private Object usage;
    private String systemFingerprint;
}

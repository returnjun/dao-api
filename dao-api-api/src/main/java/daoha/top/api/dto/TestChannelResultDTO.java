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
public class TestChannelResultDTO {
    private String channelId;
    private boolean success;
    private String message;
    private long durationMs;
}

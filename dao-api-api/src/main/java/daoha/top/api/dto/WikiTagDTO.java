package daoha.top.api.dto;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class WikiTagDTO {
    private String word;
    private Integer count;
}

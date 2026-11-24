package daoha.top.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** 模型测试页使用的渠道信息和可测试模型。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ModelTestChannelDTO {
    private String id;
    private String name;
    private String type;
    private Integer status;
    private List<String> models;
}

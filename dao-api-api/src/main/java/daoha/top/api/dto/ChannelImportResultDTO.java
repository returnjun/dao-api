package daoha.top.api.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 渠道导入结果 DTO
 *
 * @author daohaha
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChannelImportResultDTO {
    /** 新建渠道数 */
    private int imported;
    /** 更新渠道数 */
    private int updated;
    /** 跳过数（数据无效等） */
    private int skipped;
    /** 警告信息（如导入文件中的 Key 为掩码、新渠道缺少 Key 等） */
    private List<String> warnings;
}

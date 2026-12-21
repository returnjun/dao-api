package daoha.top.domain.security.service.scanner;

import daoha.top.domain.security.model.entity.SecurityFindingEntity;
import daoha.top.domain.security.model.valobj.SecuritySettings;

import java.util.List;

/** 子扫描器发布不可变的内置规则。独立扫描和网关扫描共用命中与取证逻辑。 */
public interface ISubScanner {

    List<ScanRule> rules();

    default List<SecurityFindingEntity> scan(String text, String jsonPath, String phase) {
        if (text == null || text.isEmpty()) return List.of();
        var scan = new ScanSession(rules(), phase, SecuritySettings.builder().mode("warn").build());
        scan.inspect(text, jsonPath, null);
        return scan.result(null).getFindings();
    }
}

package daoha.top.domain.security.service;

import daoha.top.domain.security.model.entity.SecurityScanResultEntity;
import daoha.top.domain.security.model.valobj.SecuritySettings;

/**
 * @author daohaha
 */
public interface ISecurityScanner {
    SecurityScanResultEntity scan(String body, String phase, SecuritySettings settings);
}

package daoha.top.api.dto;

/** 使用可空类型，避免缺失字段被反序列化为 false 并意外关闭保护。 */
public record SecuritySettingsDTO(Boolean enabled, String mode, Boolean scanUnicode,
                                  Boolean scanTools, Boolean scanNetwork, Boolean scanResponse,
                                  Boolean redactSecrets, Boolean blockOnCritical, Boolean logContent,
                                  Integer retentionDays, Long version) {
}

package daoha.top.api.dto;

/** 根据渠道和上游模型名推断的测试能力，不表示已通过实际调用。 */
public record ModelCapabilityDTO(String category, String protocol, String testType, boolean autoTest, String note) {}

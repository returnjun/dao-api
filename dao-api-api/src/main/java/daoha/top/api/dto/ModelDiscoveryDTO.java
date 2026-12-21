package daoha.top.api.dto;

import java.util.List;
import java.util.Map;

public record ModelDiscoveryDTO(String baseUrl, List<String> models, Map<String, ModelCapabilityDTO> capabilities) {}

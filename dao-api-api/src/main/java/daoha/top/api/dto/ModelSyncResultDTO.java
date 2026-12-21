package daoha.top.api.dto;

public record ModelSyncResultDTO(boolean success, String message, int added, int removed,
                                 int missing, int total, String syncedAt) {}

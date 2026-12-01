package daoha.top.domain.stats.model.valobj;

public record ModelTestSample(String model, String testedAt, Long durationMs, Integer statusCode) {}

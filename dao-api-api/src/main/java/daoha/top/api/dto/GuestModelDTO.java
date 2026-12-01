package daoha.top.api.dto;

/** 游客能读取的完整字段集合。没有历史测试时 lastTest 为 null。 */
public record GuestModelDTO(String model, LastTest lastTest) {
    public record LastTest(String testedAt, Long durationMs, Boolean successful) {}
}

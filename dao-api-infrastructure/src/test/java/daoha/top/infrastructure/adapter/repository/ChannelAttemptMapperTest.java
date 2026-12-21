package daoha.top.infrastructure.adapter.repository;

import daoha.top.domain.gateway.model.valobj.ChannelAttempt;
import daoha.top.infrastructure.dao.ILogDao;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.mapping.ResultMapping;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ChannelAttemptMapperTest {
    private static final Configuration MYBATIS = new Configuration();
    private static final String DAO = ILogDao.class.getName() + ".";

    @BeforeAll
    static void parseMapper() throws IOException {
        Path module = Path.of("dao-api-app");
        if (!Files.isDirectory(module)) module = Path.of("..").resolve(module);
        Path mapper = module.resolve("src/main/resources/mybatis/mapper/log_mapper.xml");
        try (var input = Files.newInputStream(mapper)) {
            new XMLMapperBuilder(input, MYBATIS, mapper.toString(), MYBATIS.getSqlFragments()).parse();
        }
    }

    @Test
    void metadataOnlyQueryDoesNotReadDebugBodiesOrJoinOptionalTable() {
        var detail = MYBATIS.getMappedStatement(DAO + "getLogById");
        String metadata = detail.getBoundSql(Map.of("id", "log", "includeContent", false)).getSql();
        assertFalse(metadata.contains("request_body"));
        assertFalse(metadata.contains("response_choices"));
        assertFalse(metadata.contains("request_log_attempts"));
        String content = detail.getBoundSql(Map.of("id", "log", "includeContent", true)).getSql();
        assertTrue(content.contains("request_body"));
        assertTrue(content.contains("response_choices"));
        assertTrue(content.contains("log_content = 1"));
        assertTrue(content.contains("retention_days"));
    }

    @Test
    void batchInsertAndOrderedSelectMatchTheAttemptRecord() throws Exception {
        var first = new ChannelAttempt(1, "a", "A", "m", "openai", true, 429,
                "weekly_quota_exceeded", null, null, 17, true, true, false, null);
        var second = new ChannelAttempt(2, "b", "B", "m", "openai", true, 200,
                null, null, "req_1234abcd", 31, false, false, true, "reasoning_effort=none");
        var insert = MYBATIS.getMappedStatement(DAO + "insertAttempts")
                .getBoundSql(Map.of("id", "log", "attempts", List.of(first, second)));
        assertEquals(32, insert.getParameterMappings().size());
        assertFalse(insert.getSql().contains(first.errorCode()));
        assertFalse(insert.getSql().contains(second.requestId()));
        assertEquals(first, LogRepository.toStoredAttempt(first));
        assertEquals(second, LogRepository.toStoredAttempt(second));
        var query = MYBATIS.getMappedStatement(DAO + "getAttempts");
        assertTrue(query.getBoundSql(Map.of("id", "log")).getSql().contains("WHERE log_id = ? ORDER BY attempt_no"));
        var mapping = query.getResultMaps().get(0);
        var constructor = mapping.getType().getConstructor(mapping.getConstructorResultMappings()
                .stream().map(ResultMapping::getJavaType).toArray(Class<?>[]::new));
        assertEquals(ChannelAttempt.class, constructor.getDeclaringClass());
    }

    @Test
    void unsafeOrOversizedMetadataIsDroppedWithoutLosingTheStatus() {
        var unsafe = new ChannelAttempt(1, "c", "name\r\nheader", "m".repeat(129), "openai", true, 400,
                "unsupported_parameter", "temperature", "SK-example", 17, false, false, false, "a".repeat(513));
        var stored = LogRepository.toStoredAttempt(unsafe);
        assertNull(stored.channelName());
        assertNull(stored.upstreamModel());
        assertNull(stored.requestId());
        assertNull(stored.adjustments());
        assertEquals(400, stored.statusCode());
        assertEquals("unsupported_parameter", stored.errorCode());
        assertEquals("temperature", stored.parameter());
    }
}

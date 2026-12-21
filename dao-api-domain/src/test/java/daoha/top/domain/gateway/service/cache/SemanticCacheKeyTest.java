package daoha.top.domain.gateway.service.cache;

import daoha.top.domain.channel.model.entity.ChannelEntity;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static daoha.top.domain.gateway.service.cache.SemanticCacheService.buildKey;
import static org.junit.jupiter.api.Assertions.*;

class SemanticCacheKeyTest {
    private final ChannelEntity channel = ChannelEntity.builder().id("primary").updatedAt("1")
            .modelMapping(Map.of("assistant", "chat")).build();
    private final String path = "/v1/chat/completions";
    private final String body = "{\"model\":\"assistant\",\"n\":1,\"user\":\"team1\"}";

    @Test
    void identitiesAndRouteChangesPartitionCachedResponses() {
        var routes = List.of(channel);
        var key = buildKey("project1", path, routes, body);
        assertNotNull(key);
        assertNotEquals(key, buildKey("project2", path, routes, body));
        assertNotEquals(key, buildKey("project1", "/v1/messages", routes, body));
        assertNull(buildKey("project1", path, List.of(), body));
        channel.setModelMapping(Map.of("assistant", "other"));
        assertNotEquals(key, buildKey("project1", path, routes, body));
        channel.setModelMapping(Map.of("assistant", "chat"));
        channel.setUpdatedAt("2");
        assertNotEquals(key, buildKey("project1", path, routes, body));
    }

    @Test
    void distinctRequestsCannotShareResultsButFieldOrderingIsIrrelevant() {
        var routes = List.of(channel);
        var key = buildKey("project1", path, routes, body);
        assertEquals(key, buildKey("project1", path, routes,
                "{\"user\":\"team1\",\"n\":1,\"model\":\"assistant\"}"));
        assertNotEquals(key, buildKey("project1", path, routes, body.replace("team1", "team2")));
        assertNotEquals(key, buildKey("project1", path, routes, body.replace(":1", ":2")));
    }
}

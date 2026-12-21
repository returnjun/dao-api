package daoha.top.domain.channel.service.dispatcher;

import daoha.top.domain.channel.model.entity.ApiKeyEntity;
import daoha.top.domain.channel.model.entity.ChannelEntity;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ModelRoutingPolicyTest {
    private final ChannelEntity primary = ChannelEntity.builder().id("first").status(1)
            .models(List.of("chat")).modelMapping(Map.of("assistant", "chat")).build();
    private final ChannelEntity secondary = ChannelEntity.builder().id("second").status(1)
            .models(List.of("embedding")).build();
    private final ApiKeyEntity key = ApiKeyEntity.builder().allowedChannels(List.of("first"))
            .allowedModels(List.of("assistant", "embedding")).build();

    @Test
    void catalogAndSelectionUseTheSameChannelAndAliasScope() {
        var channels = List.of(primary, secondary);
        assertEquals(List.of("assistant"), ModelRoutingPolicy.catalog(channels, key));
        assertEquals(List.of(primary), ModelRoutingPolicy.candidates(channels, "assistant", key.getAllowedChannels()));
        assertEquals("chat", primary.upstreamModel("assistant"));
        assertFalse(key.allowsModel("chat"));
        assertTrue(ModelRoutingPolicy.candidates(channels, "embedding", key.getAllowedChannels()).isEmpty());
        primary.setStatus(0);
        assertTrue(ModelRoutingPolicy.catalog(channels, key).isEmpty());
        assertTrue(ModelRoutingPolicy.candidates(channels, "assistant", key.getAllowedChannels()).isEmpty());
    }

    @Test
    void wildcardOnlySuppliesModelsAllowedByTheKey() {
        primary.setModels(List.of());
        assertEquals(List.of("assistant", "embedding"), ModelRoutingPolicy.catalog(List.of(primary), key));
        assertEquals(List.of(primary), ModelRoutingPolicy.candidates(List.of(primary), "embedding", List.of()));
        assertTrue(ModelRoutingPolicy.candidates(List.of(primary), "embedding", List.of("second")).isEmpty());
    }

    @Test
    void directoryDoesNotOfferModelIdsRejectedByTheForwardingLayer() {
        primary.setModels(List.of("chat", "bad\nname", "x".repeat(129)));
        assertEquals(List.of("chat", "assistant"), ModelRoutingPolicy.catalog(List.of(primary), null));
        assertFalse(ModelRoutingPolicy.validModel(null));
        assertTrue(ModelRoutingPolicy.candidates(List.of(primary), "bad\nname", null).isEmpty());
    }
}

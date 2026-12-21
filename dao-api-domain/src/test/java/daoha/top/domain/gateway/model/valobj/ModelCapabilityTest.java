package daoha.top.domain.gateway.model.valobj;

import daoha.top.domain.channel.model.valobj.ChannelTypeVO;
import org.junit.jupiter.api.Test;

import java.util.List;

import static daoha.top.domain.channel.model.valobj.ChannelTypeVO.*;
import static org.junit.jupiter.api.Assertions.*;

class ModelCapabilityTest {
    private static ModelCapability capability(ChannelTypeVO channel, String model) {
        return ModelCapability.infer(channel, channel.getDefaultBaseUrl(), model);
    }

    @Test
    void selectsResponsesOnlyForModernModelsOnTheOfficialHost() {
        for (String model : List.of("gpt-6-luna", "gpt-6.3-astra-healthcare", "gpt-5.4-mini", "gpt-5.3-codex", "chat-latest")) {
            var result = capability(OPENAI, model);
            assertEquals("responses", result.testType(), model);
            assertTrue(result.autoTest());
        }
        for (String model : List.of("gpt-4o", "gpt-4.1-mini-2025-04-14", "deepseek/deepseek-chat", "glm-5.3-flash")) {
            assertEquals("chat", capability(OPENAI, model).testType(), model);
        }
        assertEquals("chat", ModelCapability.infer(OPENAI, "https://api.openai.com.other/v1", "gpt-6-luna").testType());
        assertEquals("responses", ModelCapability.infer(OPENAI, "https://api.openai.com", "gpt-6-luna").testType());
    }

    @Test
    void avoidsSendingCostlyOrUnsupportedModelsToChat() {
        for (String model : List.of("tts-1-hd", "gpt-4o-mini-transcribe-2025-12-15", "gpt-4o-mini-tts", "gpt-audio-1.5", "whisper-1")) {
            var result = capability(OPENAI, model);
            assertEquals("audio", result.category());
            assertNull(result.testType());
            assertFalse(result.autoTest());
        }
        for (String model : List.of("gpt-realtime-whisper", "gpt-live-transcribe", "gpt-realtime-2.1-mini")) {
            assertEquals("realtime", capability(OPENAI, model).category());
            assertNull(capability(OPENAI, model).testType());
        }
        var image = capability(OPENAI, "gpt-image-2.6-flare");
        assertEquals("image", image.testType());
        assertFalse(image.autoTest());
        assertFalse(capability(OPENAI, "gpt-5-search-api").autoTest());
        assertFalse(capability(GEMINI, "gemini-2.5-flash-image-preview").autoTest());
    }

    @Test
    void usesDedicatedTestsForVectorsModerationAndRerank() {
        assertEquals("embeddings", capability(OPENAI, "text-embedding-3-small").testType());
        assertEquals("embeddings", capability(OLLAMA, "nomic-embed-text:latest").testType());
        assertEquals("rerank", capability(OPENAI, "BAAI/bge-reranker-v2-m3").testType());
        assertEquals("moderation", capability(OPENAI, "omni-moderation-latest").testType());
        assertFalse(capability(CLAUDE, "text-embedding-3-large").autoTest());
    }

    @Test
    void retainsNativeWireLabelsAndLeavesUnknownModelsUnclassified() {
        assertEquals("Messages", capability(CLAUDE, "claude-sonnet-4-5").protocol());
        assertEquals("generateContent", capability(GEMINI, "gemini-2.5-flash").protocol());
        assertEquals("embedContent", capability(GEMINI, "gemini-embedding-001").protocol());
        assertEquals("chat", capability(DEEPSEEK, "deepseek-v4-pro").testType());
        for (String model : List.of("private-model", "vendor/mygpt-5", "gpt-next", "unrelated-research", "")) {
            assertEquals("unknown", capability(CUSTOM, model).category());
            assertNull(capability(CUSTOM, model).testType());
            assertFalse(capability(CUSTOM, model).autoTest());
        }
    }
}

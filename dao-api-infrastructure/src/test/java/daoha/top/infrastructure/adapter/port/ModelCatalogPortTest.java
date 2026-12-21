package daoha.top.infrastructure.adapter.port;

import daoha.top.domain.channel.model.entity.ChannelEntity;
import daoha.top.domain.channel.model.valobj.ChannelTypeVO;
import daoha.top.domain.channel.model.valobj.ModelCatalogException;
import okhttp3.Headers;
import okhttp3.Request;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static daoha.top.domain.channel.model.valobj.ChannelTypeVO.*;
import static org.junit.jupiter.api.Assertions.*;

class ModelCatalogPortTest {
    private static final String KEY = "unit-input";
    private static final Headers NO_HEADERS = new Headers.Builder().build();

    @Test
    void compatibleProvidersPreserveBasePathsAndOnlyRequestModels() {
        for (var type : List.of(OPENAI, DEEPSEEK, QWEN, ZHIPU, DOUBAO, MOONSHOT)) {
            var channel = channel(type);
            Request request = ModelCatalogPort.request(channel, null);
            assertEquals(type.getDefaultBaseUrl() + "/models", request.url().toString());
            assertEquals("GET", request.method());
            assertNull(request.body());
            assertEquals("Bearer " + KEY, request.header("Authorization"));
        }
        var custom = channel(CUSTOM);
        custom.setBaseUrl("https://example.org/prefix/v1/");
        custom.setConfig(Map.of("path", "/chat/completions", "headers", Map.of("X-Tenant", "team")));
        Request request = ModelCatalogPort.request(custom, null);
        assertEquals("/prefix/v1/models", request.url().encodedPath());
        assertEquals("team", request.header("X-Tenant"));
        custom.setConfig(Map.of("headers", Map.of("Host", "another.example.org")));
        assertThrows(ModelCatalogException.class, () -> ModelCatalogPort.request(custom, null));
    }

    @Test
    void onlyRootCompatible404CanRetryAnExplicitVersionAtTheSameOrigin() {
        var channel = channel(DEEPSEEK);
        channel.setBaseUrl("https://api.deepseek.com:8443/");
        Request first = ModelCatalogPort.request(channel, null);
        assertEquals("/models", first.url().encodedPath());
        assertNull(ModelCatalogPort.alternateEndpoint(first, 401));
        assertNull(ModelCatalogPort.alternateEndpoint(first, 302));
        Request alternate = ModelCatalogPort.alternateEndpoint(first, 404);
        assertEquals("https://api.deepseek.com:8443/v1/models", alternate.url().toString());
        assertEquals("GET", alternate.method());
        assertEquals("Bearer " + KEY, alternate.header("Authorization"));
        assertNull(ModelCatalogPort.alternateEndpoint(alternate, 404));
        assertNull(ModelCatalogPort.alternateEndpoint(ModelCatalogPort.request(channel(QWEN), null), 404));
    }

    @Test
    void credentialsAndPageTokensCannotChangeOrigin() {
        Request claude = ModelCatalogPort.request(channel(CLAUDE), "claude-1");
        assertEquals("/v1/models", claude.url().encodedPath());
        assertEquals("claude-1", claude.url().queryParameter("after_id"));
        assertEquals(KEY, claude.header("x-api-key"));
        assertEquals("2023-06-01", claude.header("anthropic-version"));
        assertNull(claude.header("Authorization"));

        String token = "https://other.example.org/?q=1&key=2";
        Request gemini = ModelCatalogPort.request(channel(GEMINI), token);
        assertEquals("generativelanguage.googleapis.com", gemini.url().host());
        assertEquals("/v1beta/models", gemini.url().encodedPath());
        assertEquals(token, gemini.url().queryParameter("pageToken"));
        assertEquals(KEY, gemini.header("x-goog-api-key"));
        assertNull(gemini.url().queryParameter("key"));
        assertFalse(gemini.url().toString().contains(KEY));

        var ollama = channel(OLLAMA);
        ollama.setApiKey(null);
        Request tags = ModelCatalogPort.request(ollama, null);
        assertEquals("http://localhost:11434/api/tags", tags.url().toString());
        assertNull(tags.header("Authorization"));
    }

    @Test
    void configurationErrorsDoNotExposeCredentialsOrUrls() {
        var channel = channel(OPENAI);
        channel.setBaseUrl("invalid-scheme://" + KEY + "@example.org/v1/");
        var failure = assertThrows(ModelCatalogException.class, () -> new ModelCatalogPort().discover(channel));
        assertFalse(failure.getMessage().contains("example.org"));
        assertFalse(failure.getMessage().contains(KEY));
        assertNull(failure.getCause());
        assertEquals(0, failure.getSuppressed().length);
        channel.setBaseUrl("https://example.org/v1?key=" + KEY);
        assertThrows(ModelCatalogException.class, () -> ModelCatalogPort.request(channel, null));
        channel.setApiKey(" ");
        assertThrows(ModelCatalogException.class, () -> ModelCatalogPort.request(channel, null));
    }

    @Test
    void compatibleAndLocalIdsPreserveCaseOrderAndDistinctNames() {
        var reader = new ModelCatalogReader(OPENAI, KEY);
        assertNull(accept(reader, """
                {"data":[{"id":"a/b:free"},{"id":"A/b:free"},{"id":"a/b:free"},{"id":"ft:gpt-4o:team::abc"}]}
                """));
        assertEquals(List.of("a/b:free", "A/b:free", "ft:gpt-4o:team::abc"), reader.models());
        var local = new ModelCatalogReader(OLLAMA, null);
        assertNull(accept(local, """
                {"models":[{"name":"qwen3:8b"}]}
                """));
        assertEquals(List.of("qwen3:8b"), local.models());
    }

    @Test
    void nativePagesAreReturnedOnlyAfterCompletion() {
        var gemini = new ModelCatalogReader(GEMINI, KEY);
        assertEquals("more", accept(gemini, """
                {"models":[{"name":"models/gemini-a"}],"nextPageToken":"more"}
                """));
        assertThrows(ModelCatalogException.class, gemini::models);
        assertNull(accept(gemini, """
                {"models":[{"name":"models/gemini-b"}]}
                """));
        assertEquals(List.of("gemini-a", "gemini-b"), gemini.models());

        var claude = new ModelCatalogReader(CLAUDE, KEY);
        assertEquals("a", accept(claude, """
                {"data":[{"id":"a"}],"has_more":true,"last_id":"a"}
                """));
        assertThrows(ModelCatalogException.class, claude::models);
        assertNull(accept(claude, """
                {"data":[{"id":"b"}],"has_more":false,"last_id":"b"}
                """));
        assertEquals(List.of("a", "b"), claude.models());
    }

    @Test
    void repeatingOrUnsupportedPaginationCannotReturnPartialResults() {
        var reader = new ModelCatalogReader(GEMINI, KEY);
        accept(reader, "{\"models\":[{\"name\":\"models/a\"}],\"nextPageToken\":\"same\"}");
        assertThrows(ModelCatalogException.class,
                () -> accept(reader, "{\"models\":[{\"name\":\"models/b\"}],\"nextPageToken\":\"same\"}"));
        assertThrows(ModelCatalogException.class, reader::models);
        for (String field : List.of("\"has_more\":true", "\"next_cursor\":\"abc\"", "\"pagination\":{\"page\":1}",
                "\"total\":2", "\"meta\":{\"total_pages\":2}", "\"links\":{\"next\":\"/models?page=2\"}")) {
            assertThrows(ModelCatalogException.class, () -> accept(new ModelCatalogReader(OPENAI, KEY),
                    "{\"data\":[{\"id\":\"one\"}]," + field + "}"));
        }
        var headers = new Headers.Builder().add("Link", "</models?page=2>; rel=\"next\"").build();
        assertThrows(ModelCatalogException.class, () -> new ModelCatalogReader(OPENAI, KEY).accept(headers,
                "{\"data\":[{\"id\":\"one\"}]}".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void invalidEnvelopesAndUnsafeIdsRejectTheWholeDirectory() {
        var html = new Headers.Builder().add("Content-Type", "text/html; charset=utf-8").build();
        assertThrows(ModelCatalogException.class, () -> new ModelCatalogReader(OPENAI, KEY).accept(html,
                "{\"data\":[{\"id\":\"one\"}]}".getBytes(StandardCharsets.UTF_8)));
        for (String json : List.of("<html>bad gateway</html>", "", "{", "{}", "{\"data\":[]}", "{\"data\":[{}]}",
                "{\"data\":[{\"id\":123}]}", "{\"error\":{},\"data\":[{\"id\":\"one\"}]}",
                "{\"data\":[{\"id\":\"one\"}]}{}", "{\"data\":[],\"data\":[{\"id\":\"one\"}]}")) {
            assertThrows(ModelCatalogException.class, () -> accept(new ModelCatalogReader(OPENAI, KEY), json));
        }
        for (String id : List.of("", " ", "a,b", "a\\nb", "a/../b", "x?y", "<b>x</b>", "*", "x".repeat(129), KEY)) {
            var reader = new ModelCatalogReader(OPENAI, KEY);
            var error = assertThrows(ModelCatalogException.class,
                    () -> accept(reader, "{\"data\":[{\"id\":\"ok\"},{\"id\":\"" + id + "\"}]}"));
            assertFalse(error.getMessage().contains(KEY));
            assertThrows(ModelCatalogException.class, reader::models);
        }
    }

    private ChannelEntity channel(ChannelTypeVO type) {
        return ChannelEntity.builder().type(type).baseUrl(type.getDefaultBaseUrl() + "/").apiKey(KEY).build();
    }

    private String accept(ModelCatalogReader reader, String json) {
        return reader.accept(NO_HEADERS, json.getBytes(StandardCharsets.UTF_8));
    }
}

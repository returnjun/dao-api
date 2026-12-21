package daoha.top.infrastructure.adapter.port;

import daoha.top.domain.channel.model.valobj.ModelCatalogException;
import org.junit.jupiter.api.Test;

import static daoha.top.domain.channel.model.valobj.ChannelTypeVO.*;
import static org.junit.jupiter.api.Assertions.*;

class CatalogPreviewTargetTest {
    @Test
    void fixesOfficialRootsAndKeepsCustomPaths() {
        assertEquals("https://api.openai.com/v1", CatalogPreviewTarget.normalize("https://api.openai.com/", OPENAI, "").toString());
        assertEquals("https://generativelanguage.googleapis.com/v1beta",
                CatalogPreviewTarget.normalize("https://generativelanguage.googleapis.com", GEMINI, "").toString());
        assertEquals("/gateway/v4", CatalogPreviewTarget.normalize("https://example.org/gateway/v4/", CUSTOM, "").encodedPath());
    }

    @Test
    void rejectsRedirectTricksAndSecretsInAddresses() {
        for (String raw : new String[]{"file:///tmp/test", "https://user@example.org", "https://example.org/a/../b",
                "https://example.org/?api_key=value", "https://example.org/fragment#x", "https://example.org/embeddedkey"}) {
            assertThrows(ModelCatalogException.class, () -> CatalogPreviewTarget.normalize(raw, CUSTOM, "embeddedkey"));
        }
    }

    @Test
    void checksIpLiteralsAndLocalExceptions() {
        for (String url : new String[]{"https://127.0.0.1", "https://[::1]", "https://[fd00::1]", "https://10.0.0.7",
                "https://169.254.169.254", "https://100.100.100.200", "http://example.org"}) {
            var base = CatalogPreviewTarget.normalize(url, OPENAI, "");
            assertThrows(ModelCatalogException.class, () -> CatalogPreviewTarget.resolver(base, OPENAI, ""));
        }
        var local = CatalogPreviewTarget.normalize("http://127.0.0.1:11434", OLLAMA, "");
        assertDoesNotThrow(() -> CatalogPreviewTarget.resolver(local, OLLAMA, "").lookup("127.0.0.1"));
        assertThrows(ModelCatalogException.class, () -> CatalogPreviewTarget.resolver(local, OPENAI, "http://127.0.0.1:11435"));
        assertDoesNotThrow(() -> CatalogPreviewTarget.resolver(local, OPENAI, "http://127.0.0.1:11434"));
    }
}

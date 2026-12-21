package daoha.top.infrastructure.adapter.repository;

import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ChannelSecretCipherTest {
    private static ChannelSecretCipher freshCipher() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return new ChannelSecretCipher(Base64.getEncoder().encodeToString(key));
    }

    @Test
    void freshNonceAndAuthenticatedRecordBinding() {
        var cipher = freshCipher();
        String secret = UUID.randomUUID().toString();
        String sealed = cipher.sealKey("channel", "id", secret);
        assertTrue(sealed.startsWith("daoapi:v1:"));
        assertFalse(sealed.contains(secret));
        assertNotEquals(sealed, cipher.sealKey("channel", "id", secret));
        assertEquals(secret, cipher.open("channel", "id", sealed));
        assertThrows(IllegalStateException.class, () -> cipher.open("pool", "id", sealed));
        assertThrows(IllegalStateException.class, () -> cipher.open("channel", "id2", sealed));
        assertThrows(IllegalStateException.class, () -> freshCipher().open("channel", "id", sealed));
        assertThrows(IllegalStateException.class, () -> new ChannelSecretCipher("").open("channel", "id", sealed));
        assertThrows(IllegalArgumentException.class, () -> cipher.sealKey("channel", "id", sealed));
    }

    @Test
    void malformedOrTamperedDataFailsClosed() {
        var cipher = freshCipher();
        String value = cipher.seal("config", "id", "渠道配置");
        String changed = value.substring(0, 12) + (value.charAt(12) == 'A' ? 'B' : 'A') + value.substring(13);
        assertThrows(IllegalStateException.class, () -> cipher.open("config", "id", changed));
        assertThrows(IllegalStateException.class, () -> cipher.open("config", "id", "daoapi:v2:unknown"));
        assertThrows(IllegalStateException.class, () -> cipher.open("config", "id", "daoapi:v1:invalid"));
        assertThrows(IllegalStateException.class, () -> new ChannelSecretCipher("MTIzNA=="));
        assertThrows(IllegalStateException.class, () -> new ChannelSecretCipher("!"));
        assertThrows(IllegalArgumentException.class, () -> cipher.sealKey("channel", "id", "x".repeat(512)));
    }

    @Test
    void readsLegacyAndHandlesEmptyLocalCredentials() {
        var cipher = freshCipher();
        String legacy = UUID.randomUUID().toString();
        assertEquals(legacy, cipher.open("channel", "id", legacy));
        assertEquals(legacy, new ChannelSecretCipher("").sealKey("channel", "id", legacy));
        assertNull(cipher.sealKey("channel", "id", null));
        assertEquals("", cipher.sealKey("channel", "id", ""));
        assertEquals("", cipher.open("channel", "id", ""));
    }
}

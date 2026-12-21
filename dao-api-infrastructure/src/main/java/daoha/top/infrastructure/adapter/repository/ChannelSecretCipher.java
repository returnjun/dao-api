package daoha.top.infrastructure.adapter.repository;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

/**
 * 渠道凭据存储边界。每次写入生成独立随机 IV，认证字段与记录 ID。
 * 兼容已有明文。未配置或配置错误时，绝不把密文作为上游请求凭据。
 */
@Component
final class ChannelSecretCipher {
    private static final String PREFIX = "daoapi:v1:";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private final SecureRandom random = new SecureRandom();
    private final SecretKeySpec master;

    ChannelSecretCipher(@Value("${DAOAPI_CHANNEL_MASTER_KEY:}") String encoded) {
        if (encoded == null || encoded.isEmpty()) {
            master = null;
            return;
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(encoded);
        } catch (IllegalArgumentException invalid) {
            throw invalidMaster();
        }
        try {
            if (bytes.length != 32) throw invalidMaster();
            master = new SecretKeySpec(bytes, "AES");
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    private static IllegalStateException invalidMaster() {
        return new IllegalStateException("DAOAPI_CHANNEL_MASTER_KEY 必须为 32 字节随机密钥的标准 Base64 编码");
    }

    String sealKey(String field, String id, String value) {
        String encoded = seal(field, id, value);
        if (encoded != null && encoded.length() > 512) {
            throw new IllegalArgumentException("上游凭据超出存储长度，未保存");
        }
        return encoded;
    }

    String seal(String field, String id, String value) {
        if (value == null || value.isEmpty()) return value;
        if (value.startsWith("daoapi:")) throw new IllegalArgumentException("请填写原始上游凭据");
        if (master == null) return value;
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = cipher(Cipher.ENCRYPT_MODE, iv, field, id);
            byte[] body = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            return PREFIX + Base64.getEncoder().encodeToString(
                    ByteBuffer.allocate(iv.length + body.length).put(iv).put(body).array());
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("上游凭据加密失败，未保存");
        }
    }

    String open(String field, String id, String stored) {
        if (stored == null || !stored.startsWith("daoapi:")) return stored;
        if (!stored.startsWith(PREFIX) || master == null) throw invalidMaster();
        try {
            byte[] bytes = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
            if (bytes.length <= IV_BYTES + TAG_BITS / 8) throw new GeneralSecurityException();
            Cipher cipher = cipher(Cipher.DECRYPT_MODE, Arrays.copyOf(bytes, IV_BYTES), field, id);
            return new String(cipher.doFinal(bytes, IV_BYTES, bytes.length - IV_BYTES), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException failure) {
            throw new IllegalStateException("上游凭据认证失败，请检查主密钥及数据库记录");
        }
    }

    private Cipher cipher(int mode, byte[] iv, String field, String id) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, master, new GCMParameterSpec(TAG_BITS, iv));
        cipher.updateAAD((PREFIX + field + ":" + id).getBytes(StandardCharsets.UTF_8));
        return cipher;
    }
}

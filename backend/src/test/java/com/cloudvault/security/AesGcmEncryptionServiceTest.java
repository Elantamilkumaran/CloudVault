package com.cloudvault.security;

import com.cloudvault.config.CloudVaultProperties;
import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AesGcmEncryptionServiceTest {

    private AesGcmEncryptionService createService() {
        byte[] key = new byte[32];
        for (int i = 0; i < 32; i++) key[i] = (byte) (i + 1);
        String keyB64 = Base64.getEncoder().encodeToString(key);
        var props = new CloudVaultProperties(
                new CloudVaultProperties.SecurityProperties("test-jwt-secret-with-more-than-thirty-two-chars", 900, 3600, keyB64, "http://localhost:5173", 30),
                new CloudVaultProperties.CostProtectionProperties(true, true, "BLOCK", "BLOCK", 3600, 300, 1024 * 1024, 120)
        );
        return new AesGcmEncryptionService(props);
    }

    @Test
    void encryptAndDecryptRoundTripUsesRandomIv() {
        var service = createService();
        String secret = "{\"accessKeyId\":\"key123\",\"secretAccessKey\":\"super-secret-value\"}";

        String enc1 = service.encrypt(secret);
        String enc2 = service.encrypt(secret);

        assertThat(enc1).startsWith("v1:");
        assertThat(enc1).isNotEqualTo(enc2);
        assertThat(enc1).doesNotContain("super-secret-value");
        assertThat(service.decrypt(enc1)).isEqualTo(secret);
        assertThat(service.decrypt(enc2)).isEqualTo(secret);
    }

    @Test
    void tamperedCiphertextIsRejected() {
        var service = createService();
        String encrypted = service.encrypt("sensitive-api-key");
        String tampered = encrypted.substring(0, encrypted.length() - 3) + "AAA";

        assertThatThrownBy(() -> service.decrypt(tampered))
                .isInstanceOf(IllegalStateException.class);
    }
}

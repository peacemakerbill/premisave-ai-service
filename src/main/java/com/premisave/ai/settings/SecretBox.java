package com.premisave.ai.settings;

import com.premisave.ai.util.AiException;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Keeps the provider API keys that an administrator saves from the app unreadable in the database (AES-256-GCM). The key comes
 * from AI_ENCRYPTION_KEY, or from JWT_SECRET when that is empty. With neither, saving a secret is refused, so a key is never
 * written in the clear. Changing the encryption key makes saved keys unreadable: they must be saved again.
 */
@Component
public class SecretBox {

    private static final String PREFIX = "v1:";

    private final byte[] key;
    private final SecureRandom random = new SecureRandom();

    @Autowired
    SecretBox(@Value("${ai.encryption-key:}") String encryptionKey, @Value("${ai.jwt.secret:}") String jwtSecret) {
        this(encryptionKey != null && !encryptionKey.isBlank() ? encryptionKey : jwtSecret);
    }

    public SecretBox(String material) {
        if (material == null || material.isBlank()) {
            this.key = null;
        } else {
            try {
                this.key = MessageDigest.getInstance("SHA-256").digest(("premisave-ai-secrets:" + material.trim()).getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }

    public boolean available() {
        return key != null;
    }

    public String encrypt(String plain) {
        if (key == null) {
            throw AiException.unavailable("NO_ENCRYPTION_KEY", "Set AI_ENCRYPTION_KEY (or JWT_SECRET) in .env before saving an API key here.");
        }
        try {
            byte[] iv = new byte[12];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
            byte[] sealed = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] all = new byte[iv.length + sealed.length];
            System.arraycopy(iv, 0, all, 0, iv.length);
            System.arraycopy(sealed, 0, all, iv.length, sealed.length);
            return PREFIX + Base64.getEncoder().encodeToString(all);
        } catch (Exception e) {
            throw new IllegalStateException("Could not encrypt the value", e);
        }
    }

    /** The plain text, or null when the value cannot be read with the current key. */
    public String decrypt(String stored) {
        if (key == null || stored == null || !stored.startsWith(PREFIX)) {
            return null;
        }
        try {
            byte[] all = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, all, 0, 12));
            return new String(cipher.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }
}

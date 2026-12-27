package com.labslot.drop;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

import com.labslot.common.UnauthorizedException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class DropCryptoService {

    private static final String CODE_ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
    private static final int PBKDF2_ITERATIONS = 120_000;
    private static final int KEY_BITS = 256;
    private static final int SALT_BYTES = 16;
    private static final int IV_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final long ACTION_TOKEN_TTL_SECONDS = 300;

    private final SecureRandom random = new SecureRandom();
    private final byte[] tokenSecret;

    public DropCryptoService(@Value("${app.drop.token-secret:}") String configuredSecret) {
        if (configuredSecret != null && !configuredSecret.isBlank()) {
            this.tokenSecret = sha256Bytes(configuredSecret.getBytes(StandardCharsets.UTF_8));
        } else {
            byte[] generated = new byte[32];
            this.random.nextBytes(generated);
            this.tokenSecret = generated;
        }
    }

    public String generateCode() {
        int value = random.nextInt(900_000) + 100_000;
        return String.valueOf(value);
    }

    public String generateLegacyCode() {
        StringBuilder sb = new StringBuilder(10);
        sb.append("WP-");
        for (int i = 0; i < 4; i++) {
            sb.append(CODE_ALPHABET.charAt(random.nextInt(CODE_ALPHABET.length())));
        }
        sb.append('-');
        for (int i = 0; i < 2; i++) {
            sb.append(CODE_ALPHABET.charAt(random.nextInt(CODE_ALPHABET.length())));
        }
        return sb.toString();
    }

    public String normalizeCode(String rawCode) {
        if (rawCode == null) {
            return "";
        }
        return rawCode.trim().toUpperCase(Locale.ROOT).replaceAll("\\s+", "");
    }

    public String hashCode(String normalizedCode) {
        return sha256Hex(normalizedCode.getBytes(StandardCharsets.UTF_8));
    }

    public String sha256Hex(byte[] data) {
        return HexFormat.of().formatHex(sha256Bytes(data));
    }

    public EncodedPayload encode(byte[] plaintextUtf8, String passphrase) {
        return encodeRaw(plaintextUtf8, true, passphrase);
    }

    public EncodedPayload encodeRaw(byte[] rawBytes, boolean compress, String passphrase) {
        byte[] payload = compress ? gzip(rawBytes) : rawBytes;
        if (passphrase == null || passphrase.isBlank()) {
            return new EncodedPayload(payload, compress, false, null, null);
        }
        byte[] salt = new byte[SALT_BYTES];
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(salt);
        random.nextBytes(iv);
        try {
            SecretKeySpec key = deriveKey(passphrase, salt);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] ciphertext = cipher.doFinal(payload);
            return new EncodedPayload(
                    ciphertext,
                    compress,
                    true,
                    Base64.getEncoder().encodeToString(salt),
                    Base64.getEncoder().encodeToString(iv)
            );
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Encryption failed", ex);
        }
    }

    public byte[] decode(byte[] storedBytes, boolean encrypted, String saltB64, String ivB64, String passphrase) {
        return decodeRaw(storedBytes, true, encrypted, saltB64, ivB64, passphrase);
    }

    public byte[] decodeRaw(
            byte[] storedBytes,
            boolean compressed,
            boolean encrypted,
            String saltB64,
            String ivB64,
            String passphrase
    ) {
        byte[] payload;
        if (!encrypted) {
            payload = storedBytes;
        } else {
            if (passphrase == null || passphrase.isBlank()) {
                throw new UnauthorizedException("Passphrase required to unlock this Quick Drop");
            }
            try {
                byte[] salt = Base64.getDecoder().decode(saltB64);
                byte[] iv = Base64.getDecoder().decode(ivB64);
                SecretKeySpec key = deriveKey(passphrase, salt);
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
                payload = cipher.doFinal(storedBytes);
            } catch (GeneralSecurityException | IllegalArgumentException ex) {
                throw new UnauthorizedException("Invalid passphrase for this Quick Drop");
            }
        }
        return compressed ? gunzip(payload) : payload;
    }

    public String issueActionToken(String codeHash, Instant now) {
        long exp = now.getEpochSecond() + ACTION_TOKEN_TTL_SECONDS;
        String payload = codeHash + ":" + exp;
        String sig = hmacHex(payload);
        return exp + "." + sig;
    }

    public boolean verifyActionToken(String token, String codeHash, Instant now) {
        if (token == null || token.isBlank() || !token.contains(".")) {
            return false;
        }
        int dot = token.indexOf('.');
        String expStr = token.substring(0, dot);
        String sig = token.substring(dot + 1);
        long exp;
        try {
            exp = Long.parseLong(expStr);
        } catch (NumberFormatException ex) {
            return false;
        }
        if (exp < now.getEpochSecond()) {
            return false;
        }
        String expected = hmacHex(codeHash + ":" + exp);
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                sig.getBytes(StandardCharsets.UTF_8)
        );
    }

    private SecretKeySpec deriveKey(String passphrase, byte[] salt) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(passphrase.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_BITS);
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            byte[] encoded = factory.generateSecret(spec).getEncoded();
            return new SecretKeySpec(encoded, "AES");
        } finally {
            spec.clearPassword();
        }
    }

    private String hmacHex(String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(tokenSecret, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HMAC unavailable", ex);
        }
    }

    private byte[] gzip(byte[] raw) {
        try (ByteArrayOutputStream bos = new ByteArrayOutputStream();
             GZIPOutputStream gz = new GZIPOutputStream(bos)) {
            gz.write(raw);
            gz.finish();
            return bos.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException("Compression failed", ex);
        }
    }

    private byte[] gunzip(byte[] compressed) {
        try (GZIPInputStream gz = new GZIPInputStream(new ByteArrayInputStream(compressed));
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            gz.transferTo(bos);
            return bos.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to decompress stored drop payload", ex);
        }
    }

    private byte[] sha256Bytes(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public record EncodedPayload(byte[] bytes, boolean compressed, boolean encrypted, String saltB64, String ivB64) {
    }
}

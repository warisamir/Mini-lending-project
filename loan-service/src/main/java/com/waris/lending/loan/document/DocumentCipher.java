package com.waris.lending.loan.document;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import com.waris.lending.platform.web.DomainException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** AES-256-GCM: hides documents and notices any change to them. Each value is tied to its document and column. */
@Component
class DocumentCipher {

    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecureRandom random = new SecureRandom();
    private final SecretKeySpec key;
    private final String keyId;

    /** @param hex 64 hexadecimal digits, or empty to switch documents off */
    DocumentCipher(@Value("${lending.documents.key}") String hex) {
        if (hex.isBlank()) {
            key = null;
            keyId = null;
            return;
        }
        // The message must not show the value.
        if (!hex.matches("[0-9a-fA-F]{64}")) {
            throw new IllegalStateException("DOCUMENT_KEY must be 64 hexadecimal digits");
        }
        byte[] bytes = HexFormat.of().parseHex(hex);
        key = new SecretKeySpec(bytes, "AES");
        keyId = HexFormat.of().formatHex(sha256(bytes)).substring(0, 8);
    }

    /** Names the key without revealing it, so that a later change of key can tell old documents from new ones. */
    String keyId() {
        requireKey();
        return keyId;
    }

    byte[] encrypt(byte[] plain, String context) {
        requireKey();
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        byte[] sealed = run(Cipher.ENCRYPT_MODE, iv, plain, context);
        return ByteBuffer.allocate(iv.length + sealed.length).put(iv).put(sealed).array();
    }

    byte[] decrypt(byte[] stored, String keyId, String context) {
        requireKey();
        if (!keyId.equals(this.keyId)) {
            throw new IllegalStateException("The document was encrypted with the key " + keyId);
        }
        ByteBuffer buffer = ByteBuffer.wrap(stored);
        byte[] iv = new byte[IV_BYTES];
        buffer.get(iv);
        byte[] sealed = new byte[buffer.remaining()];
        buffer.get(sealed);
        return run(Cipher.DECRYPT_MODE, iv, sealed, context);
    }

    /** The same for equal values, and useless for guessing them without the key. */
    String fingerprint(String value) {
        requireKey();
        // Its own key, so that the encryption key has one use only.
        byte[] own = hmac(key.getEncoded(), "document-fingerprint");
        return HexFormat.of().formatHex(hmac(own, value));
    }

    private static byte[] hmac(byte[] key, String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private byte[] run(int mode, byte[] iv, byte[] input, String context) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            return cipher.doFinal(input);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("A document could not be encrypted or decrypted", ex);
        }
    }

    private void requireKey() {
        if (key == null) {
            throw DomainException.unavailable("Documents are not set up: DOCUMENT_KEY is missing");
        }
    }

    private static byte[] sha256(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

}

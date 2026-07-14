package com.dcompress.core;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * Security layer for D-Compress: AES-256 encryption + SHA-256 integrity checks.
 *
 * Password -> key derivation via PBKDF2WithHmacSHA256 (with a random salt per
 * archive) so we never use the raw password directly as a key.
 * AES-256 is used in CBC mode with a random IV per file, PKCS5 padding.
 */
public class CryptoUtils {

    private static final int PBKDF2_ITERATIONS = 200_000;
    public static final int SALT_SIZE = 16;
    private static final int IV_SIZE = 16;
    private static final int KEY_SIZE_BITS = 256;

    public static byte[] deriveKey(String password, byte[] salt) throws Exception {
        SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_SIZE_BITS);
        return factory.generateSecret(spec).getEncoded();
    }

    public static byte[] generateSalt() {
        byte[] salt = new byte[SALT_SIZE];
        new SecureRandom().nextBytes(salt);
        return salt;
    }

    /** Returns iv + ciphertext. */
    public static byte[] encrypt(byte[] data, String password, byte[] salt) throws Exception {
        byte[] key = deriveKey(password, salt);
        byte[] iv = new byte[IV_SIZE];
        new SecureRandom().nextBytes(iv);

        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
        byte[] ciphertext = cipher.doFinal(data);

        byte[] result = new byte[iv.length + ciphertext.length];
        System.arraycopy(iv, 0, result, 0, iv.length);
        System.arraycopy(ciphertext, 0, result, iv.length, ciphertext.length);
        return result;
    }

    /** Expects iv + ciphertext, as produced by encrypt(). */
    public static byte[] decrypt(byte[] blob, String password, byte[] salt) throws Exception {
        byte[] key = deriveKey(password, salt);
        byte[] iv = Arrays.copyOfRange(blob, 0, IV_SIZE);
        byte[] ciphertext = Arrays.copyOfRange(blob, IV_SIZE, blob.length);

        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
        return cipher.doFinal(ciphertext);
    }

    public static String sha256Checksum(byte[] data) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(data);
        StringBuilder sb = new StringBuilder();
        for (byte b : hash) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    public static boolean verifyChecksum(byte[] data, String expectedHex) throws Exception {
        return sha256Checksum(data).equals(expectedHex);
    }

    public static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    public static byte[] hexToBytes(String hex) {
        int len = hex.length();
        byte[] result = new byte[len / 2];
        for (int i = 0; i < len; i += 2) {
            result[i / 2] = (byte) ((Character.digit(hex.charAt(i), 16) << 4)
                    + Character.digit(hex.charAt(i + 1), 16));
        }
        return result;
    }
}

package com.example.chatapp;

import android.util.Base64;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.spec.InvalidKeySpecException;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public final class PasswordUtils {

    private static final String ALGORITHM = "PBKDF2WithHmacSHA256";
    private static final int ITERATIONS = 12000;
    private static final int KEY_LENGTH_BITS = 256;
    private static final int SALT_BYTES = 16;

    private PasswordUtils() {
    }

    public static String generateSalt() {
        byte[] salt = new byte[SALT_BYTES];
        new SecureRandom().nextBytes(salt);
        return Base64.encodeToString(salt, Base64.NO_WRAP);
    }

    public static String hashPassword(String password, String base64Salt) {
        try {
            byte[] salt = Base64.decode(base64Salt, Base64.NO_WRAP);
            PBEKeySpec spec = new PBEKeySpec(
                    password.toCharArray(),
                    salt,
                    ITERATIONS,
                    KEY_LENGTH_BITS
            );
            SecretKeyFactory factory = SecretKeyFactory.getInstance(ALGORITHM);
            byte[] hash = factory.generateSecret(spec).getEncoded();
            return Base64.encodeToString(hash, Base64.NO_WRAP);
        } catch (NoSuchAlgorithmException | InvalidKeySpecException e) {
            throw new IllegalStateException("Password hashing failed", e);
        }
    }

    public static boolean verifyPassword(
            String password,
            String base64Salt,
            String expectedBase64Hash
    ) {
        if (password == null || base64Salt == null || expectedBase64Hash == null) {
            return false;
        }
        try {
            String computed = hashPassword(password, base64Salt);
            byte[] computedBytes = Base64.decode(computed, Base64.NO_WRAP);
            byte[] expectedBytes = Base64.decode(expectedBase64Hash, Base64.NO_WRAP);
            return MessageDigest.isEqual(computedBytes, expectedBytes);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}

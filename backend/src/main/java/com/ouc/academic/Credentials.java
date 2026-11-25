package com.ouc.academic;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.qrcode.QRCodeWriter;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Semaphore;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import javax.imageio.ImageIO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
class Credentials {
    private static final String BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final Set<String> WEAK = Set.of("1234567890123456", "passwordpassword", "password12345678",
            "administrator123", "qwertyuiop123456");
    private final SecureRandom random = new SecureRandom();
    private final Argon2PasswordEncoder encoder = new Argon2PasswordEncoder(16, 32, 1, 19456, 2);
    private final Semaphore capacity = new Semaphore(4);
    private final String dummyHash;
    private final SecretKeySpec key;

    Credentials(@Value("${app.encryption-key}") String encodedKey) {
        byte[] material;
        try {
            material = Base64.getDecoder().decode(encodedKey);
        } catch (IllegalArgumentException error) {
            throw new IllegalStateException("APP_ENCRYPTION_KEY 必须为 Base64 编码的 32 字节密钥。");
        }
        if (material.length != 32) throw new IllegalStateException("请配置 APP_ENCRYPTION_KEY，长度必须为 32 字节。");
        key = new SecretKeySpec(material, "AES");
        java.util.Arrays.fill(material, (byte) 0);
        dummyHash = encoder.encode(Base64.getEncoder().encodeToString(random.generateSeed(32)));
    }

    String username(String value) {
        String name = value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
        if (!name.matches("[a-z0-9][a-z0-9._-]{2,63}")) throw ApiError.bad("账号须为 3 至 64 位字母、数字、点、下划线或短横线，以字母或数字开头。");
        return name;
    }
    String hash(String password, boolean admin) {
        int minimum = admin ? 16 : 15;
        int length = password.codePointCount(0, password.length());
        if (length < minimum || length > 128 || password.isBlank() || WEAK.contains(password.toLowerCase(Locale.ROOT))
                || password.codePoints().distinct().count() < 3) {
            throw ApiError.bad("请使用 " + minimum + " 至 128 位且不易猜测的密码。");
        }
        if (!capacity.tryAcquire()) throw ApiError.rate();
        try { return encoder.encode(password); } finally { capacity.release(); }
    }
    boolean matches(String password, String hash) {
        if (!capacity.tryAcquire()) throw ApiError.rate();
        try { return encoder.matches(password, hash == null ? dummyHash : hash); }
        finally { capacity.release(); }
    }
    byte[] secret() {
        byte[] bytes = new byte[20];
        random.nextBytes(bytes);
        return bytes;
    }
    String secretText(byte[] secret) {
        var text = new StringBuilder();
        int buffer = 0;
        int bits = 0;
        for (byte value : secret) {
            buffer = (buffer << 8) | (value & 255);
            bits += 8;
            while (bits >= 5) {
                bits -= 5;
                text.append(BASE32.charAt((buffer >> bits) & 31));
            }
        }
        if (bits != 0) text.append(BASE32.charAt((buffer << (5 - bits)) & 31));
        return text.toString();
    }
    String uri(String username, String secret) {
        String issuer = URLEncoder.encode("OUC课程演示", StandardCharsets.UTF_8);
        return "otpauth://totp/" + issuer + ":" + URLEncoder.encode(username, StandardCharsets.UTF_8)
                + "?secret=" + secret + "&issuer=" + issuer + "&digits=6&period=30";
    }
    String qr(String uri) {
        try {
            var matrix = new QRCodeWriter().encode(uri, BarcodeFormat.QR_CODE, 240, 240);
            var image = new BufferedImage(matrix.getWidth(), matrix.getHeight(), BufferedImage.TYPE_BYTE_BINARY);
            for (int y = 0; y < matrix.getHeight(); y++) {
                for (int x = 0; x < matrix.getWidth(); x++) image.setRGB(x, y, matrix.get(x, y) ? 0 : 0xffffff);
            }
            var output = new ByteArrayOutputStream();
            ImageIO.write(image, "png", output);
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(output.toByteArray());
        } catch (Exception error) {
            throw new IllegalStateException("无法生成验证器二维码。", error);
        }
    }
    Long matchStep(byte[] secret, String code, Long lastUsed) {
        if (!code.matches("[0-9]{6}")) return null;
        long now = Instant.now().getEpochSecond() / 30;
        for (long step : new long[]{now, now - 1, now + 1}) {
            if ((lastUsed == null || step > lastUsed) && MessageDigest.isEqual(code.getBytes(StandardCharsets.US_ASCII),
                    codeAt(secret, step).getBytes(StandardCharsets.US_ASCII))) return step;
        }
        return null;
    }
    static String codeAt(byte[] secret, long step) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(secret, "HmacSHA1"));
            byte[] digest = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
            int offset = digest[digest.length - 1] & 15;
            int value = ByteBuffer.wrap(digest, offset, 4).getInt() & 0x7fffffff;
            return String.format(Locale.ROOT, "%06d", value % 1_000_000);
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("无法验证动态验证码。", error);
        }
    }
    byte[] encrypt(long id, byte[] secret) {
        byte[] nonce = new byte[12];
        random.nextBytes(nonce);
        byte[] ciphertext = crypt(Cipher.ENCRYPT_MODE, id, nonce, secret);
        return ByteBuffer.allocate(1 + nonce.length + ciphertext.length).put((byte) 1).put(nonce).put(ciphertext).array();
    }
    byte[] decrypt(long id, byte[] payload) {
        if (payload == null || payload.length != 49 || payload[0] != 1) throw new IllegalStateException("验证器密文格式无效。");
        return crypt(Cipher.DECRYPT_MODE, id, java.util.Arrays.copyOfRange(payload, 1, 13),
                java.util.Arrays.copyOfRange(payload, 13, payload.length));
    }
    private byte[] crypt(int mode, long id, byte[] nonce, byte[] bytes) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, key, new GCMParameterSpec(128, nonce));
            cipher.updateAAD(ByteBuffer.allocate(8).putLong(id).array());
            return cipher.doFinal(bytes);
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("无法读取验证器配置，请核对应用加密密钥。", error);
        }
    }
}

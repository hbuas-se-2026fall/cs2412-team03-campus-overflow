package com.campusoverflow.identity.infrastructure.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 个人信息字段加密：AES-256-GCM 加解密往返、随机 IV、篡改检测、密钥长度校验、确定性摘要。
 *
 * <p>这个模块此前零测试，而它是「邮箱落库前必须加密」这条要求的最后执行点——
 * 一旦这里错了，密文可能直接是明文（或同一邮箱两次加密结果相同，泄露相等性）。
 */
class FieldEncryptorTest {

    /** 固定测试密钥：Base64 编码的 32 字节。生产环境用 CO_FIELD_KEY 注入。 */
    private static final String KEY = Base64.getEncoder().encodeToString(
            "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));

    private final FieldEncryptor encryptor = new FieldEncryptor(KEY);

    @Test
    void encryptThenDecryptReturnsOriginalText() {
        String plain = "student@example.edu.cn";

        String cipher = encryptor.encrypt(plain);

        assertThat(encryptor.decrypt(cipher)).isEqualTo(plain);
    }

    @Test
    void cipherTextIsNotThePlainText() {
        String plain = "student@example.edu.cn";

        String cipher = encryptor.encrypt(plain);

        assertThat(cipher).doesNotContain(plain);
        assertThat(cipher).doesNotContain("example");
    }

    /**
     * 同一个明文两次加密必须得到不同密文（IV 随机）。
     * 若 IV 固定，攻击者能直接看出两个账号邮箱相同，加密就失去意义。
     */
    @Test
    void sameePlainTextEncryptsToDifferentCipherTexts() {
        String plain = "student@example.edu.cn";

        String a = encryptor.encrypt(plain);
        String b = encryptor.encrypt(plain);

        assertThat(a).isNotEqualTo(b);
        assertThat(encryptor.decrypt(a)).isEqualTo(plain);
        assertThat(encryptor.decrypt(b)).isEqualTo(plain);
    }

    @Test
    void manyEncryptionsProduceManyDistinctCipherTexts() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 50; i++) {
            seen.add(encryptor.encrypt("same-plain"));
        }

        assertThat(seen).hasSize(50); // 没有一次碰撞，说明 IV 真的在变
    }

    /** GCM 自带完整性校验：密文被改动必须解密失败，而不是返回乱码。 */
    @Test
    void tamperedCipherTextIsRejected() {
        String cipher = encryptor.encrypt("student@example.edu.cn");
        byte[] raw = Base64.getDecoder().decode(cipher);
        raw[raw.length - 1] ^= 0x01; // 翻转最后一位（落在 GCM tag 上）
        String tampered = Base64.getEncoder().encodeToString(raw);

        assertThatThrownBy(() -> encryptor.decrypt(tampered))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("解密失败");
    }

    @Test
    void wrongKeyCannotDecrypt() {
        String cipher = encryptor.encrypt("student@example.edu.cn");
        FieldEncryptor other = new FieldEncryptor(Base64.getEncoder().encodeToString(
                "ffffffffffffffffffffffffffffffff".getBytes(StandardCharsets.UTF_8)));

        assertThatThrownBy(() -> other.decrypt(cipher))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void handlesUnicodeAndEmptyString() {
        assertThat(encryptor.decrypt(encryptor.encrypt("张三@学校.edu.cn"))).isEqualTo("张三@学校.edu.cn");
        assertThat(encryptor.decrypt(encryptor.encrypt(""))).isEmpty();
    }

    @Test
    void keyMustBeExactly32Bytes() {
        String shortKey = Base64.getEncoder().encodeToString("too-short".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> new FieldEncryptor(shortKey))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 字节");
    }

    /**
     * 摘要必须是确定性的（同一明文总得到同一摘要），否则 email_hash 唯一约束和
     * 「邮箱是否已注册」的查询都会失效。
     */
    @Test
    void digestIsDeterministic() {
        String a = encryptor.digest("student@example.edu.cn");
        String b = encryptor.digest("student@example.edu.cn");

        assertThat(a).isEqualTo(b);
        assertThat(a).hasSize(64); // HMAC-SHA256 → 32 字节 → 64 个 hex 字符
        assertThat(a).matches("[0-9a-f]{64}");
    }

    /** 摘要对大小写与首尾空白归一化，避免 Student@x 和 student@x 被当成两个账号。 */
    @Test
    void digestNormalisesCase() {
        assertThat(encryptor.digest("Student@Example.edu.cn"))
                .isEqualTo(encryptor.digest("student@example.edu.cn"));
    }

    @Test
    void differentInputsProduceDifferentDigests() {
        assertThat(encryptor.digest("a@x.cn")).isNotEqualTo(encryptor.digest("b@x.cn"));
    }

    @Test
    void digestIsNotReversibleToPlainText() {
        String digest = encryptor.digest("student@example.edu.cn");

        assertThat(digest).doesNotContain("student");
        assertThat(digest).doesNotContain("example");
    }

    /**
     * 当前行为记录：密文被截断到不足 12 字节 IV 时，GCM 参数构造会抛
     * IllegalArgumentException，没有被包装成统一的 IllegalStateException。
     *
     * <p>这里如实锁定现状是为了防止「悄悄变化」；是否要统一异常类型是个产品/接口决策，
     * 需要单独提 issue 讨论（会不会把底层实现细节泄露给上层）。
     */
    @Test
    void truncatedCipherTextFailsInsteadOfReturningGarbage() {
        String tooShort = Base64.getEncoder().encodeToString(new byte[5]);

        assertThatThrownBy(() -> encryptor.decrypt(tooShort))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void invalidBase64IsRejected() {
        assertThatThrownBy(() -> encryptor.decrypt("这不是合法的base64!!!"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

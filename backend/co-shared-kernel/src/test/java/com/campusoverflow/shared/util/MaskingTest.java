package com.campusoverflow.shared.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MaskingTest {

    @Test
    void masksAccountNumberKeepingPrefixAndSuffix() {
        assertThat(Masking.account("2023001217")).isEqualTo("2023****17");
        assertThat(Masking.account("123")).isEqualTo("****");
    }

    @Test
    void masksEmailLocalPart() {
        assertThat(Masking.email("alice@campus.edu")).isEqualTo("a***@campus.edu");
    }

    @Test
    void unparsableEmailIsFullyMasked() {
        assertThat(Masking.email(null)).isEqualTo("***");
        assertThat(Masking.email("not-an-email")).isEqualTo("***");
        assertThat(Masking.email("")).isEqualTo("***");
    }

    @Test
    void emailStartingWithAtSignNeverLeaksTheAddress() {
        // 本地部分为空时无首字符可保留，必须整体脱敏，不能回显 "@domain"
        assertThat(Masking.email("@campus.edu")).isEqualTo("***");
        assertThat(Masking.email("@")).isEqualTo("***");
    }

    @Test
    void accountShorterThanThresholdIsFullyMasked() {
        assertThat(Masking.account(null)).isEqualTo("****");
        assertThat(Masking.account("")).isEqualTo("****");
        assertThat(Masking.account("123456")).isEqualTo("****");
        assertThat(Masking.account("1234567")).isEqualTo("1234****67");
    }
}

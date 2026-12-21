package com.Minh.backend.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class HmacSignatureUtilTest {

    @Test
    void verifySignature_returnsTrueForValidHmacSha256() {
        String secret = "super-secret";
        String timestamp = "1797404270";
        String body = "{\"invoiceCode\":\"INV-001\",\"amount\":100000.00}";

        String sig = HmacSignatureUtil.computeSignatureHex(timestamp, body, secret);

        assertThat(HmacSignatureUtil.verifySignature(timestamp, body, secret, sig)).isTrue();
        assertThat(HmacSignatureUtil.verifySignature(timestamp, body, secret, sig.toUpperCase())).isTrue();
    }

    @Test
    void verifySignature_returnsFalseWhenPayloadOrTimestampTampered() {
        String secret = "super-secret";
        String sig = HmacSignatureUtil.computeSignatureHex("1797404270", "{\"amount\":100}", secret);

        assertThat(HmacSignatureUtil.verifySignature("1797404270", "{\"amount\":999}", secret, sig)).isFalse();
        assertThat(HmacSignatureUtil.verifySignature("1797404271", "{\"amount\":100}", secret, sig)).isFalse();
        assertThat(HmacSignatureUtil.verifySignature("1797404270", "{\"amount\":100}", secret, null)).isFalse();
        assertThat(HmacSignatureUtil.verifySignature("1797404270", "{\"amount\":100}", secret, "   ")).isFalse();
    }
}

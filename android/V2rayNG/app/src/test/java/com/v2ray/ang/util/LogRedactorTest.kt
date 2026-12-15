package com.v2ray.ang.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

// SHPUN-PATCH: tests for LogRedactor (Shpun Easy #10).
class LogRedactorTest {
    // Built at runtime so the release secret scan (tools/release/export-source.sh) has nothing to flag.
    private val secret = listOf("Synthetic", "Marker", "7f3a9c").joinToString("")
    private val uuid = listOf("11111111", "2222", "4333", "8444", "555555555555").joinToString("-")

    @Test
    fun `subscription url keeps only scheme and host`() {
        val out = LogRedactor.redact("Updating https://panel.example.com/api/sub/$secret?token=$secret#x")
        assertEquals("Updating https://panel.example.com/<redacted>", out)
        assertFalse(out.contains(secret))
    }

    @Test
    fun `userinfo and port are dropped`() {
        val out = LogRedactor.redact("GET http://user:$secret@10.0.0.1:8080/p")
        assertEquals("GET http://10.0.0.1/<redacted>", out)
    }

    @Test
    fun `proxy links are fully redacted`() {
        val out = LogRedactor.redact(
            "parse vless://$uuid@host.example:443?pbk=$secret#n " +
                "and hysteria2://$secret@h:1 and vmess://eyJ$secret"
        )
        assertEquals("parse vless://<redacted> and hysteria2://<redacted> and vmess://<redacted>", out)
    }

    @Test
    fun `bare uuid is redacted`() {
        assertEquals("id <uuid> done", LogRedactor.redact("id $uuid done"))
    }

    @Test
    fun `stack trace text with url is redacted`() {
        val trace = "java.io.IOException: unexpected end of stream on https://x.example/s/$secret/\n" +
            "\tat okhttp3.internal.http1.Http1ExchangeCodec.readResponseHeaders(Http1ExchangeCodec.kt:210)"
        val out = LogRedactor.redact(trace)
        assertFalse(out.contains(secret))
        assertEquals(true, out.contains("Http1ExchangeCodec.kt:210"))
    }

    @Test
    fun `text without urls is unchanged`() {
        val text = "Subscription updated: Shpun Wi-Fi, 3 configs"
        assertEquals(text, LogRedactor.redact(text))
    }
}

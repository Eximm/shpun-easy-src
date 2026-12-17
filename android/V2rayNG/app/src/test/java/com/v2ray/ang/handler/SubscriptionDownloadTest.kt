package com.v2ray.ang.handler

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SubscriptionDownloadTest {
    private val token = java.util.UUID(0L, 0L).toString()
    private val direct = SubscriptionDownload.DIRECT + token
    private val cdn = SubscriptionDownload.CDN + token

    private fun verify(first: String, second: String?, expected: List<String>, result: Boolean?) {
        val calls = mutableListOf<String>()
        val actual = SubscriptionDownload.fetch(first, second) {
            calls.add(it)
            if (calls.size == expected.size) result else null
        }
        assertEquals(expected, calls)
        assertEquals(result, actual)
    }

    @Test fun cdnSuccessSkipsDirectForEachSlot() {
        for (suffix in listOf("/wifi", "/mobile")) {
            verify(direct + suffix, cdn + suffix, listOf(cdn + suffix), true)
        }
    }

    @Test fun temporaryFailureRetriesOnceAndNextRefreshStartsOnCdn() {
        verify(direct, cdn, listOf(cdn, direct), true)
        verify(direct, cdn, listOf(cdn), true)
    }

    @Test fun bothUnavailable() = verify(direct, cdn, listOf(cdn, direct), null)
    @Test fun explicitRefusalStops() = verify(direct, cdn, listOf(cdn), false)
    @Test fun alreadyCdnFirst() = verify(cdn, direct, listOf(cdn, direct), true)
    @Test fun legacySingleUrl() = verify(direct, null, listOf(direct), null)
    @Test fun duplicate() = verify(direct, direct, listOf(direct), null)
    @Test fun mismatchedKey() = verify(direct, cdn + "/other", listOf(direct), null)
    @Test fun unrelatedPairKeepsOrder() {
        val url = "https://example.invalid/" + token
        verify(url, cdn, listOf(url, cdn), true)
    }
}

package com.akhm.badass

import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.util.Locale

object Blocklist {
    private val BLOCKED_DOMAINS = arrayOf(
        "google-analytics.com",
        "googletagmanager.com",
        "doubleclick.net",
        "connect.facebook.net",
        "hotjar.com",
        "mixpanel.com",
        "segment.io",
        "segment.com",
        "amplitude.com",
        "posthog.com",
        "sentry.io",
        "datadoghq.com",
        "clarity.ms"
    )

    private val EMPTY_HEADERS = mapOf(
        "Access-Control-Allow-Origin" to "*",
        "Cache-Control" to "no-store"
    )

    fun isBlocked(uri: Uri?): Boolean {
        val rawHost = uri?.host?.lowercase(Locale.ROOT) ?: return false
        val host = rawHost.trimEnd('.', '\\')
        if (host.isEmpty()) return false
        if (host == "venice.ai" || host.endsWith(".venice.ai")) return false
        if (host == "challenges.cloudflare.com") return false

        for (domain in BLOCKED_DOMAINS) {
            if (host == domain || host.endsWith(".$domain")) {
                return true
            }
        }
        return false
    }

    fun emptyResponse(): WebResourceResponse =
        WebResourceResponse(
            "text/plain",
            "utf-8",
            200,
            "OK",
            EMPTY_HEADERS,
            ByteArrayInputStream(ByteArray(0))
        )
}

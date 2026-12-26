// SPDX-FileCopyrightText: 2021, 2026 Aurora OSS
// SPDX-License-Identifier: GPL-3.0-or-later
// Adapted from Aurora Store's GoogleLoginScreen.kt and AC2DMTask.kt: same URLs, host rule and
// token request; split into functions without Android types so they can be tested.
package com.stowbox.core

import java.net.URI
import java.util.Locale

/** Google's web sign-in, as Aurora Store does it: the page's `oauth_token` cookie is exchanged for an AAS token. */
object GoogleLogin {
    const val SETUP_URL = "https://accounts.google.com/EmbeddedSetup"
    const val TOKEN_URL = "https://android.clients.google.com/auth"
    const val COOKIE = "oauth_token"

    // google.com and its country domains, and youtube.com, which the sign-in redirects through to set cookies
    private val googleHost = Regex("""^(?:[a-z0-9-]+\.)*(?:google\.(?:com|[a-z]{2}|co\.[a-z]{2}|com\.[a-z]{2})|youtube\.com)$""")

    enum class Navigation { STAY, BROWSER, BLOCK }

    fun isGoogleUrl(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        return googleHost.matches(host)
    }

    /** The login page runs JavaScript with the Google session: other sites open in the browser, other schemes nowhere. */
    fun navigation(url: String): Navigation {
        val scheme = runCatching { URI(url).scheme?.lowercase(Locale.ROOT) }.getOrNull()
        return when {
            isGoogleUrl(url) -> Navigation.STAY
            scheme == "https" || scheme == "http" -> Navigation.BROWSER
            else -> Navigation.BLOCK
        }
    }

    /** The `oauth_token` value from a `Cookie` header, as CookieManager gives it. */
    fun oauthToken(cookieHeader: String): String? = cookieHeader.split(';')
        .map { it.trim() }
        .firstOrNull { it.substringBefore('=') == COOKIE && '=' in it }
        ?.substringAfter('=')
        ?.takeIf { it.isNotEmpty() }

    /** Form fields of the token request; send them form-encoded, so a `+` in the address stays a `+`. */
    fun tokenRequest(email: String, oauthToken: String, locale: Locale): Map<String, String> = linkedMapOf(
        "lang" to locale.toString().replace("_", "-"),
        "google_play_services_version" to "19629032",
        "sdk_version" to "28",
        "device_country" to locale.country.lowercase(Locale.US),
        "Email" to email,
        "service" to "ac2dm",
        "get_accountid" to "1",
        "ACCESS_TOKEN" to "1",
        "callerPkg" to "com.google.android.gms",
        "add_account" to "1",
        "Token" to oauthToken,
        "callerSig" to "38918a453d07199354f8b19af05ec6562ced5788",
        "droidguard_results" to "null",
    )

    /** The reply's `Key=Value` lines; the AAS token is under `Token`, a refusal under `Error`. */
    fun parseResponse(body: String): Map<String, String> = body.lineSequence()
        .filter { '=' in it }
        .associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }

    /** The email from the page's JavaScript result: a JSON string, or `null` when the page didn't show it. */
    fun pageEmail(jsResult: String?): String =
        jsResult?.trim()?.takeIf { it != "null" }?.trim('"').orEmpty()
}

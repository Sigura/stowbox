// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.play

import android.content.Context
import com.aurora.gplayapi.PlayClient
import com.aurora.gplayapi.PlayException
import com.aurora.gplayapi.android.NativeDeviceProperties
import com.aurora.gplayapi.device.DeviceProfile
import com.aurora.gplayapi.device.DeviceRegistry
import com.aurora.gplayapi.engine.OkHttpEngine
import com.aurora.gplayapi.model.App
import com.aurora.gplayapi.model.AppFile
import com.aurora.gplayapi.session.AuthenticatedSession
import com.aurora.gplayapi.session.PlaySessions
import com.aurora.gplayapi.session.SessionFactory
import com.aurora.gplayapi.session.TokenType
import com.stowbox.core.DeviceInfo
import com.stowbox.core.GoogleLogin
import com.stowbox.core.RateLimiter
import com.stowbox.core.RemoteFile
import com.stowbox.crash.CrashHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** A device profile Play serves files for: this phone ("native") or one gplayapi ships. */
data class Profile(val id: String, val name: String, val device: DeviceProfile) {
    fun deviceInfo() = DeviceInfo(
        abis = device.property("Platforms").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() },
        densityDpi = device.property("Screen.Density")?.toIntOrNull() ?: 0,
        sdk = device.property("Build.VERSION.SDK_INT")?.toIntOrNull() ?: 0,
        model = device.property("Build.MODEL") ?: name,
    )
}

/** Play's own error text: the exception's name, code and reason, as gplayapi gives them. */
class PlayError(message: String, cause: Throwable? = null) : IOException(message, cause)

fun playError(e: PlayException) = PlayError(e.toString(), e)

/**
 * The one Play client of the process. Every Play request goes through [limiter]. Sessions are
 * per profile, minted from the AAS token (pasted, or from Google's web login), and stored by [SessionStore] only.
 */
object PlayRepository {
    const val NATIVE = "native"

    val limiter = RateLimiter(intervalMillis = 2_000, burst = 3)
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
    private val engine = OkHttpEngine(http)
    private val factory = SessionFactory(engine)
    private val mutex = Mutex()

    private lateinit var store: SessionStore
    private var sessions: Map<String, AuthenticatedSession> = emptyMap()
    private var nativeProfile: Profile? = null

    private val _profileId = MutableStateFlow(NATIVE)
    val profileId: StateFlow<String> = _profileId.asStateFlow()
    private val _email = MutableStateFlow<String?>(null)
    val email: StateFlow<String?> = _email.asStateFlow()

    /** Download cookies Play gave with a delivery, by file URL. */
    val cookies = ConcurrentHashMap<String, String>()

    val client = PlayClient(engine, PlaySessions {
        sessions[_profileId.value] ?: throw PlayException.RequiresAccount("account", "Sign in first")
    })

    /** Loads the stored sign-in; returns the error text if it couldn't be read. */
    suspend fun init(context: Context): String? = mutex.withLock {
        if (::store.isInitialized) return@withLock null
        store = SessionStore(context.applicationContext)
        CrashHandler.secrets = { sessions.values.flatMap { listOfNotNull(it.authToken, it.aasToken) } }
        try {
            sessions = withContext(Dispatchers.IO) { store.load() }
            _email.value = sessions.values.firstOrNull()?.email
            sessions.keys.firstOrNull()?.let { if (NATIVE !in sessions) _profileId.value = it }
            null
        } catch (e: IOException) {
            e.message
        }
    }

    /** This phone's profile, read once per process (it creates throwaway EGL contexts). */
    suspend fun native(context: Context): Profile = mutex.withLock {
        nativeProfile ?: withContext(Dispatchers.IO) {
            Profile(NATIVE, "This phone", DeviceRegistry.parse(NATIVE, NativeDeviceProperties.read(context.applicationContext)))
        }.also { nativeProfile = it }
    }

    suspend fun profiles(context: Context): List<Profile> =
        listOf(native(context)) + DeviceRegistry.available().map { Profile(it.id, it.name, it) }

    suspend fun profile(context: Context, id: String): Profile =
        profiles(context).firstOrNull { it.id == id } ?: native(context)

    /** Signs in with an AAS token for [profileId]. Throws [PlayError] with Play's text, or IOException when offline. */
    suspend fun signIn(context: Context, email: String, aasToken: String, profileId: String) {
        val profile = profile(context, profileId)
        val session = call { factory.authenticate(email.trim(), aasToken.trim(), TokenType.AAS, profile.device, Locale.getDefault()) }
        mutex.withLock {
            sessions = mapOf(profile.id to session)
            withContext(Dispatchers.IO) { store.save(sessions) }
            _email.value = session.email
            _profileId.value = profile.id
        }
    }

    /** Exchanges the web login's `oauth_token` cookie for an AAS token, then signs in with it. */
    suspend fun signInWithGoogle(context: Context, email: String, oauthToken: String, profileId: String) {
        val reply = withContext(Dispatchers.IO) {
            val form = FormBody.Builder().apply {
                GoogleLogin.tokenRequest(email, oauthToken, Locale.getDefault()).forEach { (k, v) -> add(k, v) }
            }.build()
            val request = Request.Builder().url(GoogleLogin.TOKEN_URL)
                .header("app", "com.google.android.gms")
                .header("User-Agent", "")
                .post(form)
                .build()
            http.newCall(request).execute().use { GoogleLogin.parseResponse(it.body.string()) }
        }
        val aas = reply["Token"] ?: throw PlayError("Google gave no AAS token: ${reply["Error"] ?: "no reason given"}")
        val account = reply["Email"]?.takeIf { it.isNotBlank() } ?: email.takeIf { it.isNotBlank() }
            ?: throw PlayError("Google's page didn't show the account's email; paste the token instead")
        signIn(context, account, aas, profileId)
    }

    /** Switches profile; a profile without a session gets one from the stored AAS token. */
    suspend fun useProfile(context: Context, profileId: String) {
        if (profileId in sessions) {
            _profileId.value = profileId
            return
        }
        val any = sessions.values.firstOrNull() ?: throw PlayError("Sign in first")
        val aas = any.aasToken ?: throw PlayError("The stored sign-in has no AAS token; sign in again")
        val profile = profile(context, profileId)
        val session = call { factory.authenticate(any.email, aas, TokenType.AAS, profile.device, Locale.getDefault()) }
        mutex.withLock {
            sessions = sessions + (profile.id to session)
            withContext(Dispatchers.IO) { store.save(sessions) }
            _profileId.value = profile.id
        }
    }

    /** False if Play no longer accepts the stored session for the current profile. */
    suspend fun validate(): Boolean {
        val s = sessions[_profileId.value] ?: return false
        return call { factory.validate(s) }
    }

    suspend fun signOut() = mutex.withLock {
        sessions = emptyMap()
        _email.value = null
        withContext(Dispatchers.IO) { store.clear() }
    }

    val signedIn: Boolean get() = sessions.isNotEmpty()

    /** Runs a Play request through the rate limiter, turning Play's errors into [PlayError]. */
    suspend fun <T> call(block: suspend () -> T): T {
        limiter.acquire()
        return try {
            withContext(Dispatchers.IO) { block() }
        } catch (e: PlayException) {
            throw playError(e)
        }
    }

    suspend fun details(packageName: String): App = call { client.apps.details(packageName) }

    suspend fun details(packageNames: List<String>): List<App> = call { client.apps.details(packageNames) }

    /** Whether this account bought [packageName], from its purchase history (paged, rate-limited). */
    suspend fun owns(packageName: String): Boolean {
        var offset = 0
        while (true) {
            val page = call { client.library.purchaseHistory(offset) }
            if (page.isEmpty()) return false
            if (page.any { it.packageName == packageName }) return true
            offset += page.size
            if (offset > 2000) return false
        }
    }

    /** Base and splits for the current profile; download cookies are kept for the transport. */
    suspend fun files(app: App, certificateHash: String? = null): List<RemoteFile> {
        val delivery = call { client.delivery.resolveDelivery(app.packageName, app.versionCode, app.offerType, certificateHash = certificateHash) }
        val cookie = delivery.downloadAuthCookies.joinToString("; ") { "${it.name}=${it.value}" }
        return delivery.files.filter { it.type == AppFile.Type.BASE || it.type == AppFile.Type.SPLIT }.map { f ->
            if (cookie.isNotEmpty()) cookies[f.url] = cookie
            RemoteFile(f.name, f.url, f.size, f.sha1, f.sha256, f.type == AppFile.Type.BASE)
        }
    }

    suspend fun search(query: String): List<App> = call { client.search.results(query) }.clusters.flatMap { it.apps }.distinctBy { it.packageName }
}

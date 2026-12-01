package com.arslan.drivebox.data.auth

import android.accounts.Account
import android.content.Context
import android.content.Intent
import com.arslan.drivebox.BuildConfig
import com.arslan.drivebox.data.local.PreferencesStore
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

/**
 * Manages single-account Google Sign-In and OAuth 2.0 Bearer access tokens for:
 * - Google Drive (My Drive + Shared Drives) read-only access
 * - Hidden appDataFolder read/write access for free watch-progress & Fix Match sync
 *
 * Supports thread-safe mid-stream 401 token renewal without interrupting playback.
 */
class GoogleAuthManager(
    private val context: Context,
    private val preferencesStore: PreferencesStore
) {
    companion object {
        const val SCOPE_DRIVE_READONLY = "https://www.googleapis.com/auth/drive.readonly"
        const val SCOPE_DRIVE_APPDATA = "https://www.googleapis.com/auth/drive.appdata"
        private const val OAUTH_SCOPE_STRING =
            "oauth2:$SCOPE_DRIVE_READONLY $SCOPE_DRIVE_APPDATA"
    }

    private val cachedToken = AtomicReference<String?>(null)
    private val refreshLock = Any()

    private val signInClient: GoogleSignInClient by lazy {
        val builder = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestScopes(Scope(SCOPE_DRIVE_READONLY), Scope(SCOPE_DRIVE_APPDATA))
        if (BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank()) {
            builder.requestIdToken(BuildConfig.GOOGLE_WEB_CLIENT_ID)
        }
        GoogleSignIn.getClient(context, builder.build())
    }

    fun getSignInIntent(): Intent = signInClient.signInIntent

    fun getLastSignedInAccount(): GoogleSignInAccount? =
        GoogleSignIn.getLastSignedInAccount(context)

    fun isSignedIn(): Boolean = getLastSignedInAccount() != null

    suspend fun handleSignInResult(data: Intent?): Result<GoogleSignInAccount> =
        withContext(Dispatchers.IO) {
            runCatching {
                val account = GoogleSignIn.getSignedInAccountFromIntent(data).await()
                preferencesStore.setAccount(account.email, account.displayName)
                // Warm up token immediately
                getAccessTokenBlocking(forceRefresh = true)
                account
            }
        }

    suspend fun signOut() = withContext(Dispatchers.IO) {
        cachedToken.getAndSet(null)?.let { oldToken ->
            runCatching { GoogleAuthUtil.clearToken(context, oldToken) }
        }
        runCatching { signInClient.signOut().await() }
        preferencesStore.setAccount(null, null)
    }

    /**
     * Thread-safe blocking token fetch suitable for OkHttp Interceptor / Authenticator
     * and Media3 streaming DataSources.
     */
    fun getAccessTokenBlocking(forceRefresh: Boolean = false): String? {
        val current = cachedToken.get()
        if (!forceRefresh && !current.isNullOrBlank()) {
            return current
        }

        synchronized(refreshLock) {
            val latest = cachedToken.get()
            // Another thread may have already refreshed while we waited on refreshLock
            if (!forceRefresh && !latest.isNullOrBlank()) {
                return latest
            }

            val gmsAccount = getLastSignedInAccount() ?: return null
            val androidAccount: Account = gmsAccount.account
                ?: gmsAccount.email?.let { Account(it, "com.google") }
                ?: return null

            if (forceRefresh && !latest.isNullOrBlank()) {
                runCatching { GoogleAuthUtil.clearToken(context, latest) }
                cachedToken.set(null)
            }

            return runCatching {
                val fresh = GoogleAuthUtil.getToken(context, androidAccount, OAUTH_SCOPE_STRING)
                cachedToken.set(fresh)
                fresh
            }.getOrNull()
        }
    }

    suspend fun getAccessToken(forceRefresh: Boolean = false): String? =
        withContext(Dispatchers.IO) { getAccessTokenBlocking(forceRefresh) }
}

/**
 * Injects OAuth Bearer token into Google Drive API & Media3 streaming requests.
 */
class DriveAuthInterceptor(
    private val authManager: GoogleAuthManager
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!isGoogleApiHost(request.url.host)) {
            return chain.proceed(request)
        }
        val token = authManager.getAccessTokenBlocking(forceRefresh = false)
        val authed = if (!token.isNullOrBlank()) {
            request.newBuilder()
                .header("Authorization", "Bearer $token")
                .build()
        } else {
            request
        }
        return chain.proceed(authed)
    }
}

/**
 * Seamless 401 token renewal: when Google Drive returns 401 Unauthorized mid-stream
 * or during API calls, clears the expired token, fetches a fresh OAuth token, and
 * retries the exact byte-range/API request transparently without stopping playback.
 */
class DriveTokenAuthenticator(
    private val authManager: GoogleAuthManager
) : Authenticator {
    override fun authenticate(route: Route?, response: Response): Request? {
        if (!isGoogleApiHost(response.request.url.host)) return null
        if (responseCount(response) >= 2) return null

        val failedToken = response.request.header("Authorization")?.removePrefix("Bearer ")?.trim()
        val currentToken = authManager.getAccessTokenBlocking(forceRefresh = false)

        val freshToken = if (!currentToken.isNullOrBlank() && currentToken != failedToken) {
            // Already refreshed by another concurrent request
            currentToken
        } else {
            authManager.getAccessTokenBlocking(forceRefresh = true)
        } ?: return null

        return response.request.newBuilder()
            .header("Authorization", "Bearer $freshToken")
            .build()
    }

    private fun responseCount(response: Response): Int {
        var count = 1
        var prior = response.priorResponse
        while (prior != null) {
            count++
            prior = prior.priorResponse
        }
        return count
    }
}

/**
 * Exponential backoff retry interceptor for Google Drive transient quota/server errors
 * (HTTP 429, 500, 502, 503, 504) during API scanning and metadata sync.
 */
class DriveRateLimitInterceptor(
    private val maxRetries: Int = 4
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        var attempt = 0
        var response = chain.proceed(request)

        while (attempt < maxRetries && isRetryableStatus(response.code)) {
            response.close()
            attempt++
            val baseDelayMs = (1_000.0 * 2.0.pow(attempt - 1)).toLong()
            val jitterMs = Random.nextLong(150L, 650L)
            val sleepMs = min(baseDelayMs + jitterMs, 16_000L)
            try {
                Thread.sleep(sleepMs)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException("Retry interrupted", e)
            }
            response = chain.proceed(request)
        }
        return response
    }

    private fun isRetryableStatus(code: Int): Boolean =
        code == 429 || code == 500 || code == 502 || code == 503 || code == 504
}

private fun isGoogleApiHost(host: String): Boolean =
    host.endsWith("googleapis.com", ignoreCase = true) ||
        host.endsWith("googleusercontent.com", ignoreCase = true)

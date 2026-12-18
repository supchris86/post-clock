package com.williamsfyi.clock.sync

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * The Mailflare sign-in Post Clock keeps: the server, the email and Mailflare's session (30 days, like
 * clock.williamsfyi.com and Clock for Pebble). The password is never stored.
 */
object ClockSession {
    private const val PREFS = "post_clock_session"
    const val DEFAULT_HOST = "mail.williamsfyi.com"
    const val SESSION_DAYS = 30L

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun host(c: Context): String = prefs(c).getString("host", null) ?: DEFAULT_HOST
    fun email(c: Context): String? = prefs(c).getString("email", null)
    fun token(c: Context): String? = prefs(c).getString("token", null)
    fun signedInAt(c: Context): Long = prefs(c).getLong("at", 0)
    fun signedIn(c: Context) = token(c) != null

    /** The person chose to use Post Clock on this phone only (no Mailflare), or used it that way before. */
    fun localChosen(c: Context) = prefs(c).getBoolean("local", false)
    fun chooseLocal(c: Context) = prefs(c).edit().putBoolean("local", true).apply()

    /** Mailflare ended the sign-in (rather than the person signing out). */
    fun expired(c: Context) = prefs(c).getBoolean("expired", false)
    fun setExpired(c: Context, v: Boolean) = prefs(c).edit().putBoolean("expired", v).apply()

    fun save(c: Context, host: String, email: String, token: String) {
        prefs(c).edit().putString("host", host).putString("email", email).putString("token", token).putLong("at", System.currentTimeMillis()).apply()
    }

    /** Forgets the session (Mailflare ended it, or signing out). The email and server stay, to sign in again. */
    fun forget(c: Context) {
        prefs(c).edit().remove("token").remove("at").apply()
    }
}

/** Mailflare's own sign-in: email and password, then an authenticator code if the account asks for one. */
object MailflareSignIn {
    sealed interface Step {
        data class Session(val token: String) : Step
        data class NeedsCode(val challengeToken: String) : Step
        data class Failed(val message: String) : Step
    }

    private val json = "application/json; charset=utf-8".toMediaType()
    internal var http: OkHttpClient = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build()
    /** For the tests: where the server is (normally https://host). */
    internal var base: (String) -> String = { host -> "https://$host" }

    private fun post(host: String, path: String, body: JSONObject, bearer: String? = null): Pair<Int, JSONObject> {
        val req = Request.Builder().url(base(host) + path).post(body.toString().toRequestBody(json)).header("Accept", "application/json")
        bearer?.let { req.header("Authorization", "Bearer $it") }
        http.newCall(req.build()).execute().use { r ->
            return r.code to runCatching { JSONObject(r.body?.string().orEmpty()) }.getOrDefault(JSONObject())
        }
    }

    private fun explain(code: Int, body: JSONObject): String = when (body.optString("code")) {
        "invalid_credentials" -> "That email and password didn't match."
        "code_mismatch" -> "That code didn't match. Wait for the next one and try again."
        "rate_limited" -> "Too many tries. Wait a minute and try again."
        "account_disabled" -> "This Mailflare account is turned off."
        "verification_failed" -> "This server asks for a browser check at sign-in, which the app can't do."
        "verification_required" -> "This account signs in with a passkey, which the app can't use."
        "passkey_expired" -> "The sign-in took too long. Start again."
        else -> body.optString("error").ifEmpty { null }?.let { "Mailflare: $it" } ?: "Couldn't sign in (HTTP $code)."
    }

    suspend fun signIn(host: String, email: String, password: String): Step = withContext(Dispatchers.IO) {
        runCatching {
            val (code, body) = post(host, "/api/auth/login", JSONObject().put("email", email.trim()).put("password", password))
            when {
                code == 200 && body.optBoolean("mfaRequired") -> {
                    val methods = body.optJSONArray("methods") ?: JSONArray()
                    if ((0 until methods.length()).none { methods.optString(it) in setOf("totp", "recovery") })
                        Step.Failed("This account signs in with a passkey, which the app can't use.")
                    else Step.NeedsCode(body.getString("challengeToken"))
                }
                code == 200 && body.optString("token").isNotEmpty() -> Step.Session(body.getString("token"))
                code == 404 -> Step.Failed("No Mailflare found at $host. Check the server.")
                else -> Step.Failed(explain(code, body))
            }
        }.getOrElse { Step.Failed("Couldn't reach $host. Check your connection.") }
    }

    suspend fun verify(host: String, challengeToken: String, code: String): Step = withContext(Dispatchers.IO) {
        runCatching {
            val (status, body) = post(host, "/api/auth/mfa/verify", JSONObject().put("challengeToken", challengeToken).put("code", code.trim().replace(" ", "")))
            if (status == 200 && body.optString("token").isNotEmpty()) Step.Session(body.getString("token")) else Step.Failed(explain(status, body))
        }.getOrElse { Step.Failed("Couldn't reach $host. Check your connection.") }
    }

    fun signOut(host: String, token: String) {
        runCatching { post(host, "/api/auth/logout", JSONObject(), bearer = token) }
    }
}

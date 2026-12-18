package com.williamsfyi.clock.sync

import android.content.Context
import android.util.Base64
import androidx.annotation.VisibleForTesting
import com.best.deskclock.BuildConfig
import com.google.android.gms.tasks.Tasks
import com.google.crypto.tink.apps.webpush.WebPushHybridDecrypt
import com.google.crypto.tink.subtle.EllipticCurves
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.security.SecureRandom
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Instant changes: whenever the clock changes in Mailflare (an edit on the web or the Pebble, an alarm starting to ring,
 * Stop or Snooze on any device), the Worker sends this phone a Firebase data message encrypted for it (RFC 8291 keys
 * made here) with the new revision and what is ringing. Post Clock then fetches the clock and rings, stops or updates.
 */
object ClockPush {
    private const val RENEW_MS = 7L * 24 * 3600 * 1000

    private fun prefs(c: Context) = c.getSharedPreferences("post_clock_push", Context.MODE_PRIVATE)

    fun configured(c: Context): Boolean =
        BuildConfig.FIREBASE && runCatching { FirebaseApp.getApps(c).isNotEmpty() || FirebaseApp.initializeApp(c) != null }.getOrDefault(false)

    /** Registers this phone with the Worker when needed. Blocking. Returns why it couldn't, or null. */
    fun ensure(c: Context): String? {
        if (!configured(c)) return "This copy of Post Clock was built without Firebase"
        val token = ClockSession.token(c) ?: return "Not signed in"
        val fcm = runCatching { Tasks.await(FirebaseMessaging.getInstance().token, 30, TimeUnit.SECONDS) }
            .getOrElse { return "Google Play services didn't give a push token" }
        val p = prefs(c)
        if (p.getString("token", null) == fcm && p.getString("session", null) == token &&
            System.currentTimeMillis() - p.getLong("at", 0) < RENEW_MS) return null

        val keys = EllipticCurves.generateKeyPair(EllipticCurves.CurveType.NIST_P256)
        val publicKey = EllipticCurves.pointEncode(EllipticCurves.CurveType.NIST_P256, EllipticCurves.PointFormatType.UNCOMPRESSED, (keys.public as ECPublicKey).w)
        val privateKey = (keys.private as ECPrivateKey).s.toByteArray().let { b -> ByteArray(32).also { out -> val n = minOf(32, b.size); System.arraycopy(b, b.size - n, out, 32 - n, n) } }
        val auth = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val device = UUID.randomUUID().toString()
        val api = ClockApi(ClockSession.host(c), token)
        val ok = try {
            api.registerPush(JSONObject().put("fcmToken", fcm).put("deviceClientId", device)
                .put("keys", JSONObject().put("p256dh", b64(publicKey)).put("auth", b64(auth))))
        } catch (e: SignedOutException) { return "Signed out" } catch (e: Exception) { return "No connection to the server" }
        if (!ok) return "The server doesn't send Post Clock wake-ups yet"
        p.getString("device", null)?.let { old -> api.unregisterPush(JSONObject().put("deviceClientId", old)) }
        p.edit()
            .putString("token", fcm).putString("session", token).putLong("at", System.currentTimeMillis())
            .putString("device", device).putString("pub", b64(publicKey)).putString("priv", b64(privateKey)).putString("auth", b64(auth))
            .apply()
        return null
    }

    fun registered(c: Context) = prefs(c).getString("device", null) != null

    /** Stops the wake-ups for this phone (signing out). Blocking. */
    fun remove(c: Context) {
        val p = prefs(c)
        val device = p.getString("device", null)
        val token = ClockSession.token(c) ?: p.getString("session", null)
        if (device != null && token != null) ClockApi(ClockSession.host(c), token).unregisterPush(JSONObject().put("deviceClientId", device))
        p.edit().clear().apply()
    }

    /** A Firebase data message: `d` this phone's id, `p` the encrypted change. */
    fun deliver(c: Context, data: Map<String, String>): Boolean {
        val p = prefs(c)
        val device = p.getString("device", null) ?: return false
        if (data["d"] != device) return false
        val sealed = data["p"]?.let { runCatching { Base64.decode(it, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING) }.getOrNull() } ?: return false
        val plain = runCatching {
            WebPushHybridDecrypt.Builder()
                .withAuthSecret(unb64(p.getString("auth", null)!!))
                .withRecipientPublicKey(unb64(p.getString("pub", null)!!))
                .withRecipientPrivateKey(unb64(p.getString("priv", null)!!))
                .build().decrypt(sealed, null)
        }.getOrNull() ?: return false
        val change = clockChange(plain) ?: return false
        ClockRepo.init(c)
        // Something stopped elsewhere is quieted here even before the clock arrives.
        ClockMirror.quietIfNotRinging(c, change.second)
        runBlocking { ClockRepo.refresh() }
        return true
    }

    /** `{"@type":"PostClockChange","rev":12,"ringing":["alarm:…"]}` → (rev, ringing keys), or null for anything else. */
    @VisibleForTesting
    fun clockChange(plain: ByteArray): Pair<Int, List<String>>? = runCatching {
        val o = JSONObject(String(plain, Charsets.UTF_8))
        if (o.optString("@type") != "PostClockChange") return null
        val r = o.optJSONArray("ringing")
        o.optInt("rev") to (0 until (r?.length() ?: 0)).map { r!!.optString(it) }
    }.getOrNull()

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    private fun unb64(s: String) = Base64.decode(s, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
}

/** Firebase Cloud Messaging: the Worker's wake-ups, and token changes. */
class ClockMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        ClockPush.deliver(applicationContext, message.data)
    }

    override fun onNewToken(token: String) {
        if (ClockSession.signedIn(applicationContext)) runCatching { ClockPush.ensure(applicationContext) }
    }
}

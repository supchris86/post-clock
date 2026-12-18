package com.williamsfyi.clock.sync

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class SignedOutException : IOException("Mailflare ended this sign-in")

/**
 * The Worker's Clock API with Mailflare's session in the Authorization header
 * (mail.williamsfyi.com/pebble/clock/api/…, the same one Clock for Pebble uses).
 */
class ClockApi(private val host: String, private val token: String) {
    class Answer(val status: Int, val snapshot: Snapshot?)

    private fun url(path: String) = base(host) + "/pebble/clock/api/" + path

    private fun call(method: String, path: String, body: JSONObject?): Pair<Int, JSONObject> {
        val req = Request.Builder().url(url(path))
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .method(method, body?.toString()?.toRequestBody(JSON))
            .build()
        http.newCall(req).execute().use { r ->
            if (r.code == 401) throw SignedOutException()
            val o = runCatching { JSONObject(r.body?.string().orEmpty()) }.getOrDefault(JSONObject())
            return r.code to o
        }
    }

    private fun answer(r: Pair<Int, JSONObject>): Answer {
        val (code, o) = r
        if (code != 200 && code != 409) throw IOException("Clock answered $code")
        return Answer(code, ClockJson.snapshot(o))
    }

    fun get(): Snapshot = answer(call("GET", "state", null)).snapshot ?: throw IOException("Clock sent no clock")

    /** Saves the given sections, based on [baseRev]; 409 (with the newer clock) if another device saved first. */
    fun put(sections: JSONObject, baseRev: Int): Answer =
        answer(call("PUT", "state", JSONObject().put("state", sections).put("baseRev", baseRev)))

    /** stop, snooze, toggle, add, delete, timer, timer-cancel. */
    fun action(body: JSONObject): Snapshot? {
        val (code, o) = call("POST", "action", body)
        if (code == 404 || code == 400) return null // already gone (deleted on another device)
        if (code != 200) throw IOException("Clock answered $code")
        return ClockJson.snapshot(o)
    }

    fun registerPush(body: JSONObject): Boolean = call("POST", "app-push", body).first in 200..299
    fun unregisterPush(body: JSONObject) { runCatching { call("DELETE", "app-push", body) } }

    companion object {
        private val JSON = "application/json".toMediaType()
        internal var http: OkHttpClient = OkHttpClient.Builder().callTimeout(25, TimeUnit.SECONDS).build()
        /** For the tests: where the server is (normally https://host). */
        internal var base: (String) -> String = { host -> "https://$host" }
    }
}

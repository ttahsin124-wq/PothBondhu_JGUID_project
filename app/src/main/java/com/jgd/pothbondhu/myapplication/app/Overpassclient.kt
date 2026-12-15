package com.jgd.pothbondhu.myapplication.app

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * Shared Overpass API client.
 *
 * - Tries several Overpass servers in order until one answers.
 * - Prefers IPv4 and gives up on a slow server after CALL_TIMEOUT_SEC seconds.
 * - Returns the raw JSON text, so each screen can parse what it needs.
 *
 * Usage (inside a coroutine):
 *     val json = OverpassClient.query(overpassQl)
 */
object OverpassClient {

    private const val TAG = "OverpassClient"
    private const val USER_AGENT = "PothBondhu/1.0 (Emergency App Bangladesh)"
    private const val CALL_TIMEOUT_SEC = 12L

    private val MIRRORS = listOf(
        "https://overpass.kumi.systems/api/interpreter",
        "https://overpass.private.coffee/api/interpreter",
        "https://overpass-api.de/api/interpreter"
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    val all = Dns.SYSTEM.lookup(hostname)
                    val v4 = all.filterIsInstance<Inet4Address>()
                    return if (v4.isNotEmpty()) v4 else all
                }
            })
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
            .callTimeout(CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Sends [overpassQuery] to each mirror until one succeeds.
     * Throws IOException if every mirror fails.
     */
    suspend fun query(overpassQuery: String): String = withContext(Dispatchers.IO) {
        var lastError: Exception? = null

        for (mirror in MIRRORS) {
            try {
                Log.d(TAG, "Trying Overpass mirror: $mirror")

                val body = FormBody.Builder().add("data", overpassQuery).build()
                val request = Request.Builder()
                    .url(mirror)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/json")
                    .post(body)
                    .build()

                client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} from $mirror")
                    val text = resp.body?.string()
                        ?: throw IOException("Empty response from $mirror")
                    // Broken mirrors answer HTTP 200 with an HTML error page, so check it is JSON
                    if (!text.trimStart().startsWith("{")) throw IOException("Non-JSON response from $mirror")
                    return@withContext text
                }
            } catch (e: Exception) {
                Log.w(TAG, "Mirror failed: $mirror -> ${e.javaClass.simpleName}: ${e.message}")
                lastError = e
            }
        }

        throw IOException(
            "Could not reach the map servers. Check your internet connection and try again.",
            lastError
        )
    }

    /** Plain GET with the same client, for fallback APIs such as Photon. */
    suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} from $url")
            resp.body?.string() ?: throw IOException("Empty response from $url")
        }
    }
}
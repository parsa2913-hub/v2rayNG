package com.v2ray.ang.handler

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.telephony.TelephonyManager
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.CoreConfigManager
import com.v2ray.ang.core.CoreNativeManager
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.service.RealPingExecutionLimiter
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay

/**
 * Anonymous connection-quality measurement.
 *
 * Takes the user's own config, swaps only the HTTP "Host" header for a few candidate hosts, and
 * measures how well each one works on the network the phone is on right now. The results (candidate,
 * operator, success, delay, jitter) are sent to the panel, which learns what works on which operator.
 *
 * Design rules:
 * - Disclosed: the user sees a notice on first launch and can turn it off in Settings. Nothing runs
 *   before the notice was shown, and nothing runs when it is off.
 * - Anonymous and minimal: a random install id, the network type / operator code and the numbers
 *   above. No IP address, no user name, no visited sites, no traffic content.
 * - Light: a few candidates per run, a few samples each, one test at a time, at most one run per
 *   [MIN_INTERVAL_MS], and only a few hundred bytes per test.
 * - Safe: it only measures. It never changes the selected config or touches the running connection.
 */
object NetworkQualityProbe {
    private const val PREF_ENABLED = "pref_quality_probe_enabled"
    private const val PREF_NOTICE_SHOWN = "pref_quality_probe_notice_shown"
    private const val PREF_ANON_ID = "pref_quality_probe_anon_id"
    private const val PREF_LAST_RUN = "pref_quality_probe_last_run"
    private const val PREF_PENDING = "pref_quality_probe_pending"

    private const val MIN_INTERVAL_MS = 6L * 60 * 60 * 1000
    private const val MAX_CANDIDATES_PER_RUN = 12
    private const val SAMPLES_PER_CANDIDATE = 3
    private const val MAX_PENDING_RESULTS = 300
    private const val GAP_BETWEEN_TESTS_MS = 400L
    private const val HTTP_TIMEOUT_MS = 8000

    /** Panel endpoints (relative to the subscription's origin). To be provided by the panel. */
    private const val CANDIDATES_PATH = "/probe/candidates"
    private const val REPORT_PATH = "/probe/report"

    /** Used only when the panel does not provide a list yet. The real, large list lives on the panel. */
    private val seedCandidates = listOf("play.google.com", "docs.github.com")

    private val running = AtomicBoolean(false)

    // ---- settings ----

    fun isEnabled(): Boolean = MmkvManager.decodeSettingsBool(PREF_ENABLED, true)

    fun setEnabled(enabled: Boolean) {
        MmkvManager.encodeSettings(PREF_ENABLED, enabled)
        if (!enabled) MmkvManager.encodeSettings(PREF_PENDING, "")
    }

    fun noticeShown(): Boolean = MmkvManager.decodeSettingsBool(PREF_NOTICE_SHOWN, false)

    fun markNoticeShown() {
        MmkvManager.encodeSettings(PREF_NOTICE_SHOWN, true)
    }

    // ---- run ----

    /** Runs one measurement round if everything allows it. Safe to call often. */
    suspend fun maybeRun(context: Context) {
        if (!isEnabled() || !noticeShown()) return
        val now = System.currentTimeMillis()
        val last = MmkvManager.decodeSettingsString(PREF_LAST_RUN)?.toLongOrNull() ?: 0L
        if (now - last < MIN_INTERVAL_MS) return
        if (!running.compareAndSet(false, true)) return
        try {
            val reference = findReference(context) ?: return
            MmkvManager.encodeSettings(PREF_LAST_RUN, now.toString())

            val network = currentNetworkLabel(context)
            val candidates = fetchCandidates(reference.origin, network).take(MAX_CANDIDATES_PER_RUN)
            val results = JsonArray()
            for (candidate in candidates) {
                if (!isEnabled()) break
                measure(reference.configJson, candidate)?.let { results.add(it) }
                delay(GAP_BETWEEN_TESTS_MS)
            }
            if (results.size() > 0) {
                appendPending(network, results)
            }
            upload(reference.origin)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "QualityProbe: run failed", e)
        } finally {
            running.set(false)
        }
    }

    private class Reference(val configJson: String, val origin: String?)

    /** A config of the selected subscription that has an HTTP Host header we can vary. */
    private fun findReference(context: Context): Reference? {
        val selectedGuid = MmkvManager.getSelectServer().orEmpty()
        val selected = MmkvManager.decodeServerConfig(selectedGuid)
        val subscriptionId = selected?.subscriptionId.orEmpty()

        val guids = MmkvManager.decodeAllServerList().filter { guid ->
            MmkvManager.decodeServerConfig(guid)?.let {
                it.configType != EConfigType.POLICYGROUP &&
                    it.configType != EConfigType.PROXYCHAIN &&
                    (subscriptionId.isEmpty() || it.subscriptionId == subscriptionId)
            } ?: false
        }
        // The selected config first, then the rest of the subscription.
        val ordered = (listOf(selectedGuid) + guids).distinct().take(30)
        for (guid in ordered) {
            val result = CoreConfigManager.getV2rayConfig4Speedtest(context, guid)
            if (!result.status) continue
            val root = parse(result.content) ?: continue
            if (findHostHeaders(root) != null) {
                val subUrl = MmkvManager.decodeSubscription(
                    MmkvManager.decodeServerConfig(guid)?.subscriptionId.orEmpty()
                )?.url
                return Reference(result.content, originOf(subUrl))
            }
        }
        return null
    }

    private fun parse(json: String): JsonObject? =
        try {
            JsonParser.parseString(json).takeIf { it.isJsonObject }?.asJsonObject
        } catch (_: Exception) {
            null
        }

    /** The `headers` object of the first outbound that uses an HTTP header on raw/tcp transport. */
    private fun findHostHeaders(root: JsonObject): JsonObject? {
        val outbounds = root.getAsJsonArray("outbounds") ?: return null
        for (outbound in outbounds) {
            val stream = outbound.asJsonObject.getAsJsonObject("streamSettings") ?: continue
            for (key in listOf("tcpSettings", "rawSettings")) {
                val headers = stream.getAsJsonObject(key)
                    ?.getAsJsonObject("header")
                    ?.getAsJsonObject("request")
                    ?.getAsJsonObject("headers") ?: continue
                if (headers.has("Host")) return headers
            }
        }
        return null
    }

    /** Median delay, jitter and failures of [candidate] on the current network. */
    private suspend fun measure(configJson: String, candidate: String): JsonObject? {
        val root = parse(configJson) ?: return null
        val headers = findHostHeaders(root) ?: return null
        headers.add("Host", JsonArray().apply { add(candidate) })
        val config = root.toString()
        val testUrl = SettingsManager.getDelayTestUrl()

        val delays = ArrayList<Long>()
        var failures = 0
        repeat(SAMPLES_PER_CANDIDATE) {
            val ms = RealPingExecutionLimiter.run(EConfigType.CUSTOM) {
                CoreNativeManager.measureOutboundDelay(config, testUrl)
            }
            if (ms > 0) delays.add(ms) else failures++
            delay(150)
        }
        val sorted = delays.sorted()
        return JsonObject().apply {
            addProperty("h", candidate)
            addProperty("ok", sorted.size)
            addProperty("fail", failures)
            addProperty("ms", if (sorted.isEmpty()) -1L else sorted[sorted.size / 2])
            addProperty("jit", if (sorted.size < 2) 0L else sorted.last() - sorted.first())
            addProperty("ts", System.currentTimeMillis() / 1000)
        }
    }

    // ---- panel communication ----

    private fun fetchCandidates(origin: String?, network: String): List<String> {
        if (origin == null) return seedCandidates
        return try {
            val url = URL("$origin$CANDIDATES_PATH?n=${java.net.URLEncoder.encode(network, "UTF-8")}")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = HTTP_TIMEOUT_MS
                readTimeout = HTTP_TIMEOUT_MS
                requestMethod = "GET"
            }
            try {
                if (conn.responseCode !in 200..299) return seedCandidates
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val list = JsonParser.parseString(body).asJsonArray
                    .mapNotNull { runCatching { it.asString.trim() }.getOrNull() }
                    .filter { it.isNotEmpty() && it.length <= 255 }
                if (list.isEmpty()) seedCandidates else list.shuffled()
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            seedCandidates
        }
    }

    private fun appendPending(network: String, results: JsonArray) {
        val pending = parsePending()
        val batch = JsonObject().apply {
            addProperty("n", network)
            add("r", results)
        }
        pending.add(batch)
        // Keep the stored data bounded.
        var total = pending.sumOf { it.asJsonObject.getAsJsonArray("r").size() }
        while (total > MAX_PENDING_RESULTS && pending.size() > 1) {
            total -= pending.remove(0).asJsonObject.getAsJsonArray("r").size()
        }
        MmkvManager.encodeSettings(PREF_PENDING, pending.toString())
    }

    private fun parsePending(): JsonArray =
        try {
            JsonParser.parseString(MmkvManager.decodeSettingsString(PREF_PENDING).orEmpty())
                .takeIf { it.isJsonArray }?.asJsonArray ?: JsonArray()
        } catch (_: Exception) {
            JsonArray()
        }

    /** Sends the stored results; they are kept and retried next time if the panel cannot take them. */
    private fun upload(origin: String?) {
        if (origin == null) return
        val pending = parsePending()
        if (pending.size() == 0) return
        val payload = JsonObject().apply {
            addProperty("v", 1)
            addProperty("id", anonymousId())
            add("batches", pending)
        }
        try {
            val conn = (URL("$origin$REPORT_PATH").openConnection() as HttpURLConnection).apply {
                connectTimeout = HTTP_TIMEOUT_MS
                readTimeout = HTTP_TIMEOUT_MS
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            try {
                conn.outputStream.use { it.write(payload.toString().toByteArray()) }
                if (conn.responseCode in 200..299) {
                    MmkvManager.encodeSettings(PREF_PENDING, "")
                }
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            // Keep the results and try again on the next run.
        }
    }

    private fun anonymousId(): String {
        val existing = MmkvManager.decodeSettingsString(PREF_ANON_ID)
        if (!existing.isNullOrEmpty()) return existing
        return UUID.randomUUID().toString().also { MmkvManager.encodeSettings(PREF_ANON_ID, it) }
    }

    private fun originOf(url: String?): String? =
        try {
            val uri = URI(url.orEmpty())
            if (uri.scheme == null || uri.host == null) null
            else buildString {
                append(uri.scheme).append("://").append(uri.host)
                if (uri.port != -1) append(":").append(uri.port)
            }
        } catch (_: Exception) {
            null
        }

    /** "wifi", "cell:<MCC+MNC>" or "unknown". Never anything more precise than the operator code. */
    @Suppress("DEPRECATION")
    private fun currentNetworkLabel(context: Context): String {
        return try {
            val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return "unknown"
            var cellular = false
            for (network in connectivity.allNetworks) {
                val caps = connectivity.getNetworkCapabilities(network) ?: continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                ) {
                    return "wifi"
                }
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) cellular = true
            }
            if (!cellular) return "unknown"
            val telephony = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
                ?: return "unknown"
            val operator = telephony.networkOperator.orEmpty()
            if (operator.length in 5..6) "cell:$operator" else "unknown"
        } catch (_: Exception) {
            "unknown"
        }
    }
}

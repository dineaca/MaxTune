/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.modules

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.util.AtomicFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Songs a module searched and found no acceptable match for, kept for hours and across restarts.
 * Keys include the module revision (changed by every update or saved configuration) and the requested
 * quality, so a changed module is asked again.
 */
internal class ModuleMissStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "modules/misses.json"))
    private val entries = ConcurrentHashMap<String, Pair<String, Long>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    @Volatile private var loaded = false
    private var saveJob: Job? = null

    fun contains(key: String): Boolean {
        load()
        val entry = entries[key] ?: return false
        if (entry.second > System.currentTimeMillis()) return true
        entries.remove(key, entry)
        return false
    }

    fun add(key: String, moduleId: String) {
        load()
        val now = System.currentTimeMillis()
        entries[key] = moduleId to now + TTL_MS
        if (entries.size > MAX_ENTRIES) {
            entries.entries.removeIf { it.value.second <= now }
            entries.entries.sortedBy { it.value.second }.take((entries.size - MAX_ENTRIES).coerceAtLeast(0)).forEach { entries.remove(it.key) }
        }
        save()
    }

    fun clear(moduleId: String) {
        load()
        if (entries.entries.removeIf { it.value.first == moduleId }) save()
    }

    private fun load() {
        if (loaded) return
        synchronized(lock) {
            if (loaded) return
            try {
                if (file.baseFile.exists()) {
                    val root = JSONObject(file.readFully().toString(Charsets.UTF_8))
                    val values = root.optJSONObject("entries") ?: JSONObject()
                    val now = System.currentTimeMillis()
                    values.keys().forEach { key ->
                        val item = values.optJSONArray(key) ?: return@forEach
                        val expires = item.optLong(1)
                        if (expires > now) entries[key] = item.optString(0) to minOf(expires, now + TTL_MS)
                    }
                }
            } catch (_: Exception) {
                entries.clear()
            }
            loaded = true
        }
    }

    private fun save() {
        synchronized(lock) {
            if (saveJob?.isActive == true) return
            saveJob = scope.launch {
                delay(SAVE_DELAY_MS)
                val now = System.currentTimeMillis()
                val values = JSONObject()
                entries.forEach { (key, value) -> if (value.second > now) values.put(key, JSONArray().put(value.first).put(value.second)) }
                val bytes = JSONObject().put("version", 1).put("entries", values).toString().toByteArray()
                try {
                    file.baseFile.parentFile?.mkdirs()
                    val output = file.startWrite()
                    try { output.write(bytes); file.finishWrite(output) } catch (error: Exception) { file.failWrite(output); throw error }
                } catch (_: Exception) { }
            }
        }
    }

    companion object {
        private const val TTL_MS = 6 * 60 * 60_000L
        private const val MAX_ENTRIES = 4096
        private const val SAVE_DELAY_MS = 5_000L

        fun key(vararg parts: String): String = MessageDigest.getInstance("SHA-256")
            .digest(parts.joinToString("") { "${it.length}:$it" }.toByteArray())
            .joinToString("") { "%02x".format(it.toInt() and 255) }
    }
}

/**
 * Per-module timing and failure history: time limits adapt to how long a module usually takes, and a
 * module that keeps failing is skipped for a while instead of costing every song a wait.
 */
internal class ModuleLookupStats {
    private class Stats {
        var searchMs = -1.0
        var streamMs = -1.0
        var failures = 0
        var openUntil = 0L
    }

    private val stats = ConcurrentHashMap<String, Stats>()

    private fun of(key: String) = stats.getOrPut(key) { Stats() }

    fun searchLimit(key: String): Long = synchronized(of(key)) { of(key).searchMs }
        .takeIf { it >= 0 }?.let { (it * 3 + 1_500).toLong().coerceIn(MIN_SEARCH_MS, MAX_SEARCH_MS) } ?: DEFAULT_SEARCH_MS

    fun streamLimit(key: String): Long = synchronized(of(key)) { of(key).streamMs }
        .takeIf { it >= 0 }?.let { (it * 3 + 2_000).toLong().coerceIn(MIN_STREAM_MS, MAX_STREAM_MS) } ?: DEFAULT_STREAM_MS

    fun searched(key: String, elapsedMs: Long) = of(key).let { value ->
        synchronized(value) {
            value.searchMs = average(value.searchMs, elapsedMs)
            value.failures = 0
            value.openUntil = 0
        }
    }

    fun streamed(key: String, elapsedMs: Long) = of(key).let { value ->
        synchronized(value) {
            value.streamMs = average(value.streamMs, elapsedMs)
            value.failures = 0
            value.openUntil = 0
        }
    }

    fun failed(key: String) = of(key).let { value ->
        synchronized(value) {
            value.failures++
            if (value.failures >= FAILURE_THRESHOLD) {
                val backoff = (BREAK_MS shl (value.failures - FAILURE_THRESHOLD).coerceAtMost(3)).coerceAtMost(MAX_BREAK_MS)
                value.openUntil = System.currentTimeMillis() + backoff
            }
        }
    }

    fun open(key: String): Boolean = stats[key]?.let { synchronized(it) { it.openUntil > System.currentTimeMillis() } } == true

    fun reset(moduleId: String) {
        stats.keys.removeIf { it == moduleId || it.startsWith("$moduleId:") }
    }

    private fun average(current: Double, sample: Long): Double = if (current < 0) sample.toDouble() else current * 0.7 + sample * 0.3

    private companion object {
        const val DEFAULT_SEARCH_MS = 8_000L
        const val MIN_SEARCH_MS = 4_000L
        const val MAX_SEARCH_MS = 10_000L
        const val DEFAULT_STREAM_MS = 12_000L
        const val MIN_STREAM_MS = 5_000L
        const val MAX_STREAM_MS = 15_000L
        const val FAILURE_THRESHOLD = 3
        const val BREAK_MS = 2 * 60_000L
        const val MAX_BREAK_MS = 15 * 60_000L
    }
}

private val LosslessOutputTypes = setOf(
    AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_DEVICE,
    AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_HDMI,
    AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_LINE_DIGITAL,
)

/** Whether a wired, USB, HDMI or line output is connected, the outputs that carry lossless audio unchanged. */
internal fun Context.hasLosslessOutput(): Boolean = try {
    getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.any { it.type in LosslessOutputTypes } == true
} catch (_: Exception) { false }

package com.buddy.voyagerx.core

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.Locale

/**
 * 单个模型的本地额度配置与使用记录。
 */
data class ModelQuota(
    val key: String,
    var label: String,
    var limit: Int,
    /** 滚动窗口时长（分钟），默认 1440 = 24 小时 */
    var windowMinutes: Int = 1440,
    /** 窗口内每次发送的时间戳（毫秒） */
    val timestamps: MutableList<Long> = mutableListOf(),
    /** 由 Gemini 限流提示自动校准的解除时间（毫秒，0 表示未触发官方限流） */
    var cooldownUntil: Long = 0L,
    /** 最近一次识别到的限流原文 */
    var limitBanner: String = ""
) {
    val windowMs: Long
        get() = windowMinutes.coerceAtLeast(1) * 60_000L

    fun prune(now: Long = System.currentTimeMillis()) {
        val cutoff = now - windowMs
        timestamps.removeAll { it < cutoff }
        if (cooldownUntil in 1..now) {
            cooldownUntil = 0L
            limitBanner = ""
        }
    }

    fun isRateLimited(now: Long = System.currentTimeMillis()): Boolean {
        prune(now)
        return cooldownUntil > now
    }

    fun used(now: Long = System.currentTimeMillis()): Int {
        prune(now)
        return timestamps.size
    }

    fun remaining(now: Long = System.currentTimeMillis()): Int {
        prune(now)
        if (cooldownUntil > now) return 0
        return (limit - timestamps.size).coerceAtLeast(0)
    }

    /** 返回距离下次额度恢复的毫秒数（0 表示满额或无需等待） */
    fun resetRemainingMs(now: Long = System.currentTimeMillis()): Long {
        prune(now)
        if (cooldownUntil > now) return cooldownUntil - now
        val oldest = timestamps.minOrNull() ?: return 0L
        return (oldest + windowMs - now).coerceAtLeast(0L)
    }
}

/**
 * 本地额度仓库（voyager_quota.json）：按模型记录滚动窗口用量，并支持官方限流提示自动校准重置时间。
 */
class QuotaStore {

    val models: MutableList<ModelQuota> = mutableListOf()

    @Volatile
    var activeModelKey: String = "pro"

    private var lastAutoRecordAt: Long = 0L

    @Synchronized
    fun ensureDefaults() {
        if (models.isNotEmpty()) return
        models.addAll(
            listOf(
                ModelQuota(key = "helium", label = "Helium", limit = 100, windowMinutes = 1440),
                ModelQuota(key = "pro", label = "Pro", limit = 100, windowMinutes = 1440),
                ModelQuota(key = "thinking", label = "Thinking", limit = 50, windowMinutes = 1440),
                ModelQuota(key = "flash", label = "Flash", limit = 300, windowMinutes = 1440),
                ModelQuota(key = "deep_research", label = "Deep Research", limit = 20, windowMinutes = 1440),
                ModelQuota(key = "image", label = "绘图", limit = 100, windowMinutes = 1440)
            )
        )
    }

    @Synchronized
    fun getOrCreate(key: String, label: String = key): ModelQuota {
        ensureDefaults()
        val norm = key.lowercase(Locale.ROOT)
        return models.firstOrNull { it.key == norm } ?: ModelQuota(
            key = norm,
            label = label,
            limit = 100,
            windowMinutes = 1440
        ).also { models.add(it) }
    }

    @Synchronized
    fun activeModel(): ModelQuota = getOrCreate(activeModelKey)

    /** 自动记一次发送（带 2.5 秒防抖，避免同一条消息重复计次） */
    @Synchronized
    fun recordAutoUsage(modelKey: String, now: Long = System.currentTimeMillis()): Boolean {
        if (now - lastAutoRecordAt < 2500L) return false
        lastAutoRecordAt = now
        activeModelKey = modelKey.lowercase(Locale.ROOT)
        val m = getOrCreate(activeModelKey)
        m.prune(now)
        m.timestamps.add(now)
        return true
    }

    /** 手动增减次数（delta = +1 或 -1） */
    @Synchronized
    fun adjust(modelKey: String, delta: Int, now: Long = System.currentTimeMillis()) {
        val m = getOrCreate(modelKey)
        m.prune(now)
        if (delta > 0) {
            repeat(delta) { m.timestamps.add(now) }
        } else if (delta < 0) {
            repeat(-delta) {
                if (m.timestamps.isNotEmpty()) {
                    m.timestamps.removeAt(m.timestamps.lastIndex)
                }
            }
            if (m.timestamps.size < m.limit) {
                m.cooldownUntil = 0L
                m.limitBanner = ""
            }
        }
    }

    @Synchronized
    fun resetModel(modelKey: String) {
        val m = getOrCreate(modelKey)
        m.timestamps.clear()
        m.cooldownUntil = 0L
        m.limitBanner = ""
    }

    @Synchronized
    fun updateRule(modelKey: String, limit: Int, windowMinutes: Int) {
        val m = getOrCreate(modelKey)
        m.limit = limit.coerceIn(1, 100_000)
        m.windowMinutes = windowMinutes.coerceIn(5, 30 * 1440)
        m.prune()
    }

    /** 检测到 Gemini 界面限流提示时自动校准重置时间 */
    @Synchronized
    fun applyRateLimit(
        modelKey: String,
        resetAtMs: Long,
        rawText: String,
        now: Long = System.currentTimeMillis()
    ): Boolean {
        val m = getOrCreate(modelKey)
        m.prune(now)
        val targetReset = if (resetAtMs > now) resetAtMs else now + m.windowMs
        // 避免同一条限流横幅反复刷写
        if (m.cooldownUntil > now && kotlin.math.abs(m.cooldownUntil - targetReset) < 60_000L && m.limitBanner == rawText) {
            return false
        }
        m.cooldownUntil = targetReset
        m.limitBanner = rawText.take(120)
        return true
    }

    @Synchronized
    fun totalUsedToday(now: Long = System.currentTimeMillis()): Int {
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val dayStart = cal.timeInMillis
        return models.sumOf { m -> m.timestamps.count { it >= dayStart } }
    }

    @Synchronized
    fun toJson(): JSONObject = JSONObject().apply {
        runCatching {
            put("version", 1)
            put("activeModelKey", activeModelKey)
            put("models", JSONArray().apply {
                models.forEach { m ->
                    m.prune()
                    put(JSONObject().apply {
                        put("key", m.key)
                        put("label", m.label)
                        put("limit", m.limit)
                        put("windowMinutes", m.windowMinutes)
                        put("cooldownUntil", m.cooldownUntil)
                        put("limitBanner", m.limitBanner)
                        put("timestamps", JSONArray().apply {
                            m.timestamps.forEach { put(it) }
                        })
                    })
                }
            })
        }
    }

    companion object {
        private const val TAG = "VoyagerX/Quota"

        fun load(file: File?): QuotaStore {
            val qs = QuotaStore()
            if (file != null && file.exists()) {
                runCatching {
                    val o = JSONObject(Store.read(file))
                    qs.activeModelKey = o.optString("activeModelKey", "pro")
                    o.optJSONArray("models")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val mo = arr.optJSONObject(i) ?: continue
                            val tsList = mutableListOf<Long>()
                            mo.optJSONArray("timestamps")?.let { tArr ->
                                for (k in 0 until tArr.length()) {
                                    tsList.add(tArr.optLong(k, 0L))
                                }
                            }
                            qs.models.add(
                                ModelQuota(
                                    key = mo.optString("key", "pro"),
                                    label = mo.optString("label", "Pro"),
                                    limit = mo.optInt("limit", 100),
                                    windowMinutes = mo.optInt("windowMinutes", 1440),
                                    timestamps = tsList,
                                    cooldownUntil = mo.optLong("cooldownUntil", 0L),
                                    limitBanner = mo.optString("limitBanner", "")
                                ).apply { prune() }
                            )
                        }
                    }
                }.onFailure { Log.e(TAG, "load quota failed, using defaults", it) }
            }
            qs.ensureDefaults()
            return qs
        }

        fun formatDuration(ms: Long): String {
            if (ms <= 0L) return "已就绪"
            val totalMin = (ms / 60_000L).coerceAtLeast(1L)
            val hours = totalMin / 60
            val mins = totalMin % 60
            return when {
                hours >= 24 -> "${hours / 24}天${hours % 24}小时"
                hours > 0 && mins > 0 -> "${hours}小时${mins}分"
                hours > 0 -> "${hours}小时"
                else -> "${mins}分钟"
            }
        }

        /**
         * 从 Gemini 界面的中英文限流提示文本中解析重置时间戳（毫秒）。
         * 返回 null 表示这段文本不是限流提示；返回 >0 表示解析到的具体重置时刻；返回 0L 表示确认限流但未写明具体时间。
         */
        fun parseRateLimitResetMs(text: String, now: Long = System.currentTimeMillis()): Long? {
            val t = text.trim()
            if (t.length < 8 || t.length > 300) return null
            val lower = t.lowercase(Locale.ROOT)
            val isLimitNotice =
                ("上限" in t && ("已达" in t || "达到" in t || "限额" in t || "额度" in t || "次数" in t)) ||
                    ("配额" in t && ("用完" in t || "上限" in t || "不足" in t)) ||
                    ("限制" in t && ("已达" in t || "达到" in t || "重置" in t || "重试" in t)) ||
                    ("reached" in lower && "limit" in lower) ||
                    ("limit" in lower && ("reset" in lower || "until" in lower || "try again" in lower)) ||
                    ("quota" in lower && ("exceeded" in lower || "limit" in lower || "reached" in lower))
            if (!isLimitNotice) return null

            // 1) 相对时长：如 "2小时30分钟" / "2 hours 15 minutes" / "45分钟" / "3 hours"
            val cnHm = Regex("(\\d+)\\s*小时(?:\\s*(\\d+)\\s*分钟?)?").find(t)
            if (cnHm != null) {
                val h = cnHm.groupValues[1].toLongOrNull() ?: 0L
                val m = cnHm.groupValues[2].toLongOrNull() ?: 0L
                return now + (h * 60 + m) * 60_000L
            }
            val cnMin = Regex("(\\d+)\\s*分钟").find(t)
            if (cnMin != null) {
                val m = cnMin.groupValues[1].toLongOrNull() ?: 0L
                if (m > 0) return now + m * 60_000L
            }
            val enHm = Regex("(\\d+)\\s*(?:h|hr|hrs|hour|hours)(?:\\s*(?:and\\s*)?(\\d+)\\s*(?:m|min|mins|minute|minutes))?").find(lower)
            if (enHm != null) {
                val h = enHm.groupValues[1].toLongOrNull() ?: 0L
                val m = enHm.groupValues[2].toLongOrNull() ?: 0L
                if (h > 0 || m > 0) return now + (h * 60 + m) * 60_000L
            }
            val enMin = Regex("(\\d+)\\s*(?:min|mins|minute|minutes)").find(lower)
            if (enMin != null) {
                val m = enMin.groupValues[1].toLongOrNull() ?: 0L
                if (m > 0) return now + m * 60_000L
            }

            // 2) 绝对钟点：如 "18:30" / "6:30 PM" / "明天 08:00"
            val clock = Regex("(\\d{1,2}):(\\d{2})\\s*(am|pm)?").find(lower)
            if (clock != null) {
                var hour = clock.groupValues[1].toIntOrNull() ?: return 0L
                val minute = clock.groupValues[2].toIntOrNull() ?: return 0L
                val ampm = clock.groupValues[3]
                if (ampm == "pm" && hour in 1..11) hour += 12
                if (ampm == "am" && hour == 12) hour = 0
                if (hour in 0..23 && minute in 0..59) {
                    val cal = Calendar.getInstance().apply {
                        timeInMillis = now
                        set(Calendar.HOUR_OF_DAY, hour)
                        set(Calendar.MINUTE, minute)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    if ("明天" in t || "tomorrow" in lower || cal.timeInMillis <= now) {
                        cal.add(Calendar.DAY_OF_YEAR, 1)
                    }
                    return cal.timeInMillis
                }
            }
            return 0L
        }
    }
}

package com.livechart.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

enum class ExcpKind { Normal, Cancelled, PartlyCancelled, Diverted, Rescheduled, Changed }

/** Cancellation / diversion / reschedule notice for one train (NTES TrainExcpInfo). */
data class TrainException(
    val trainNo: String,
    val kind: ExcpKind,
    /** Readable lines, e.g. "Cancelled on 14-Dec-2026", "Diverted via ...". */
    val lines: List<String>,
    val checkedAt: Long,
) {
    val isProblem: Boolean get() = kind != ExcpKind.Normal
}

object TrainAlerts {

    /**
     * NTES returns "No Exceptional Details found…" in AlertMsg when the train runs
     * normally. Otherwise the reply holds lists whose field names vary, so every
     * English text value is collected and classified by keywords.
     */
    suspend fun check(ntes: NtesClient, trainNo: String): TrainException {
        val obj = try {
            ntes.call("service=TrainRunningMob&subService=TrainExcpInfo&trainNo=$trainNo")
        } catch (e: IrctcException) {
            val m = e.message.orEmpty()
            if (m.contains("no exceptional", true)) return TrainException(trainNo, ExcpKind.Normal, emptyList(), System.currentTimeMillis())
            throw e
        }
        val alert = obj.s("AlertMsg").ifEmpty { obj.s("alertMsg") }
        if (alert.contains("no exceptional", true)) return TrainException(trainNo, ExcpKind.Normal, emptyList(), System.currentTimeMillis())
        val texts = ArrayList<String>()
        fun walk(v: Any?, key: String) {
            when (v) {
                is JSONObject -> {
                    // Join simple fields of one row into one line.
                    val parts = v.keys().asSequence().filterNot { it.contains("hindi", true) || it.endsWith("H") && it.length > 3 }
                        .mapNotNull { k -> v.opt(k).takeIf { it is String || it is Number }?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != "null" }?.let { k to it } }
                        .toList()
                    val nested = v.keys().asSequence().filter { v.opt(it) is JSONArray || v.opt(it) is JSONObject }.toList()
                    if (nested.isEmpty() && parts.isNotEmpty() && key.isNotEmpty()) texts += parts.joinToString(" · ") { "${it.first}: ${it.second}" }
                    nested.forEach { walk(v.opt(it), it) }
                }
                is JSONArray -> for (i in 0 until v.length()) walk(v.opt(i), key)
            }
        }
        walk(obj, "")
        if (alert.isNotEmpty()) texts.add(0, alert)
        val all = texts.joinToString(" ").lowercase()
        val kind = when {
            "partially cancel" in all || "partly cancel" in all || "short terminat" in all || "short origin" in all -> ExcpKind.PartlyCancelled
            "fully cancel" in all || "cancel" in all -> ExcpKind.Cancelled
            "divert" in all -> ExcpKind.Diverted
            "reschedul" in all -> ExcpKind.Rescheduled
            texts.isEmpty() -> ExcpKind.Normal
            else -> ExcpKind.Changed
        }
        return TrainException(trainNo, kind, texts.distinct().take(20), System.currentTimeMillis())
    }

    // ------------------------------------------------------------- cache

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("train_alerts", Context.MODE_PRIVATE)

    fun cached(ctx: Context, trainNo: String): TrainException? = runCatching {
        val o = JSONObject(prefs(ctx).getString(trainNo, null) ?: return null)
        TrainException(trainNo, ExcpKind.valueOf(o.getString("kind")), o.getJSONArray("lines").let { a -> (0 until a.length()).map { a.getString(it) } }, o.getLong("at"))
    }.getOrNull()

    fun save(ctx: Context, e: TrainException) {
        prefs(ctx).edit().putString(e.trainNo, JSONObject().put("kind", e.kind.name).put("lines", JSONArray(e.lines)).put("at", e.checkedAt).toString()).apply()
    }

    /** Uses the cache for 3 hours, otherwise asks NTES. */
    suspend fun get(ctx: Context, ntes: NtesClient, trainNo: String, force: Boolean = false): TrainException? {
        val c = cached(ctx, trainNo)
        if (!force && c != null && System.currentTimeMillis() - c.checkedAt < 3 * 3600_000L) return c
        return runCatching { check(ntes, trainNo) }.getOrNull()?.also { save(ctx, it) } ?: c
    }

    // ------------------------------------------------------------- special trains

    enum class SpecialKind(val label: String) { Kumbh("Kumbh / Mela"), Exam("Exam special"), Festival("Festival special"), Holiday("Holiday / Summer"), Other("Special") }

    fun isSpecial(t: TrainListItem): Boolean {
        val n = t.name.uppercase()
        return t.number.startsWith("0") || "SPL" in n || "SPECIAL" in n || "SF SP" in n
    }

    fun specialKind(name: String): SpecialKind {
        val n = name.uppercase()
        return when {
            listOf("KUMBH", "MELA", "MAGH", "KUMB").any { it in n } -> SpecialKind.Kumbh
            listOf("EXAM", "PARIKSHA", "RRB", "NTPC", "UPSC", "SSC", "NEET", "JEE", "CET").any { it in n } -> SpecialKind.Exam
            listOf("HOLI", "DIWALI", "DEEPAWALI", "CHHATH", "PUJA", "DURGA", "DUSSEHRA", "EID", "FESTIVAL", "FEST", "NAVRATRI", "GANESH", "PONGAL", "SABARIMALA").any { it in n } -> SpecialKind.Festival
            listOf("SUMMER", "HOLIDAY", "WINTER", "VACATION", "XMAS", "CHRISTMAS").any { it in n } -> SpecialKind.Holiday
            else -> SpecialKind.Other
        }
    }

    /** Train numbers seen in earlier train lists, to mark new special trains. */
    fun knownSpecials(ctx: Context): Set<String> = prefs(ctx).getStringSet("known_specials", emptySet()) ?: emptySet()
    fun newSpecials(ctx: Context): Set<String> = prefs(ctx).getStringSet("new_specials", emptySet()) ?: emptySet()

    /** Returns specials that were not in the previous list. */
    fun updateSpecials(ctx: Context, list: List<TrainListItem>): List<TrainListItem> {
        val specials = list.filter { isSpecial(it) }
        val known = knownSpecials(ctx)
        val fresh = if (known.isEmpty()) emptyList() else specials.filter { it.number !in known }
        val keepNew = (newSpecials(ctx) + fresh.map { it.number }).filter { n -> specials.any { it.number == n } }.toSet()
        prefs(ctx).edit().putStringSet("known_specials", specials.map { it.number }.toSet()).putStringSet("new_specials", keepNew).apply()
        return fresh
    }
}

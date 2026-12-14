package com.livechart.app.data

import android.content.Context

/**
 * Offline station names and coordinates bundled in assets/stations.txt
 * (from datameet/railways, CC0). Used for full names of passing stations,
 * placing trains on the map and GPS station alarms.
 */
object StationDb {
    data class Info(val code: String, val name: String, val lat: Double?, val lon: Double?)

    @Volatile
    private var map: Map<String, Info> = emptyMap()

    fun init(ctx: Context) {
        if (map.isNotEmpty()) return
        synchronized(this) {
            if (map.isNotEmpty()) return
            map = runCatching { ctx.assets.open("stations.txt").bufferedReader().useLines { parse(it) } }.getOrDefault(emptyMap())
        }
    }

    /** Stations renamed after 2016 (old code -> new code, new name). */
    private val RENAMED = mapOf(
        "ALD" to ("PRYJ" to "Prayagraj Jn"),
        "ALY" to ("PRRB" to "Prayagraj Rambagh"),
        "COI" to ("PCOI" to "Prayagraj Chheoki"),
        "MGS" to ("DDU" to "Pt. Deen Dayal Upadhyaya Jn"),
        "FD" to ("AYM" to "Ayodhya Cantt"),
        "JHS" to ("VGLJ" to "Virangana Lakshmibai Jhansi Jn"),
        "HBJ" to ("RKMP" to "Rani Kamlapati"),
        "CSTM" to ("CSMT" to "Chhatrapati Shivaji Maharaj Terminus"),
        "MUV" to ("BSBS" to "Banaras"),
        "IDH" to ("SIRN" to "Shivaji Nagar"),
    )
    private val OLD_CODES = RENAMED.keys

    internal fun parse(lines: Sequence<String>): Map<String, Info> {
        val m = lines.filter { it.isNotBlank() && !it.startsWith("#") }.mapNotNull { l ->
            val p = l.split("|")
            if (p.size < 4) null else Info(p[0], titleCase(p[1]), p[2].toDoubleOrNull(), p[3].toDoubleOrNull())
        }.associateBy { it.code }.toMutableMap()
        RENAMED.forEach { (old, nw) ->
            val o = m[old] ?: return@forEach
            val cur = m[nw.first]
            if (cur == null || cur.lat == null) m[nw.first] = o.copy(code = nw.first, name = nw.second)
        }
        return m
    }

    /** True for signal cabins and block huts, which have no train board. */
    fun isCabin(i: Info): Boolean = i.name.contains("cabin", true) || i.name.contains("block hut", true) || i.name.endsWith(" Bh")

    /** For tests: load from a file path. */
    internal fun loadFile(path: String) { map = java.io.File(path).useLines { parse(it) } }

    fun get(code: String): Info? = map[code.trim().uppercase()]

    /** Full station name, or null when unknown. */
    fun name(code: String): String? = get(code)?.name?.takeIf { it.isNotBlank() }

    fun latLon(code: String): Pair<Double, Double>? = get(code)?.let { i -> if (i.lat != null && i.lon != null) i.lat to i.lon else null }

    fun titleCase(s: String): String {
        val t = s.trim().replace(Regex("\\s+"), " ")
        if (t.any { it.isLowerCase() }) return t
        return t.lowercase().split(" ").joinToString(" ") { w ->
            when (w) {
                "jn", "jn." -> "Jn"
                "rd", "rd." -> "Rd"
                else -> w.replaceFirstChar { it.uppercase() }
            }
        }
    }

    /** Best station for a typed name or code ("orai", "new delhi", "PRYJ"). Junctions and exact matches win. */
    fun find(query: String): Info? {
        val q = query.trim().lowercase()
            .replace(Regex("\\b(railway|station|rly|stn)\\b"), "")
            .replace(Regex("\\bjunction\\b"), "jn").replace("jn.", "jn")
            .replace(Regex("\\s+"), " ").trim()
        if (q.isEmpty()) return null
        if (q.length <= 5) map[q.uppercase()]?.let { i -> return RENAMED[i.code]?.let { map[it.first] } ?: i }
        // Old names (Allahabad, Jhansi, Mughalsarai...) map to the renamed station.
        val pool = map.values.filter { !isCabin(it) }
        fun n(i: Info) = i.name.lowercase().replace(".", "")
        fun current(i: Info) = RENAMED[i.code]?.let { map[it.first] } ?: i
        val hit = pool.filter { n(it) == q }.minByOrNull { it.code.length }
            ?: listOf("jn", "central", "cantt", "terminal", "city").firstNotNullOfOrNull { suf -> pool.firstOrNull { n(it) == "$q $suf" } }
            ?: pool.firstOrNull { n(it).replace(" ", "") == q.replace(" ", "") || n(it).replace(" ", "") == q.replace(" ", "") + "jn" }
            ?: pool.filter { n(it).startsWith("$q ") }.sortedWith(compareBy({ !n(it).contains(" jn") }, { it.name.length })).firstOrNull()
            ?: pool.filter { n(it).contains(q) }.sortedWith(compareBy({ !n(it).contains(" jn") }, { it.name.length })).firstOrNull()
        return hit?.let { current(it) }
    }

    fun inBox(south: Double, north: Double, west: Double, east: Double): List<Info> =
        map.values.filter { it.code !in OLD_CODES && it.lat != null && it.lon != null && it.lat in south..north && it.lon in west..east }

    /** Great-circle distance in km. */
    fun km(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
        val r = 6371.0
        val dLat = Math.toRadians(b.first - a.first)
        val dLon = Math.toRadians(b.second - a.second)
        val h = Math.sin(dLat / 2).let { it * it } +
            Math.cos(Math.toRadians(a.first)) * Math.cos(Math.toRadians(b.first)) * Math.sin(dLon / 2).let { it * it }
        return 2 * r * Math.asin(Math.sqrt(h))
    }
}

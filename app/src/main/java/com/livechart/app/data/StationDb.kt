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
            map = safely { ctx.assets.open("stations.txt").bufferedReader().useLines { parse(it) } }.getOrDefault(emptyMap())
            index = null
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
    internal fun loadFile(path: String) { map = java.io.File(path).useLines { parse(it) }; index = null }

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

    /** Big junctions and terminals: used for the map at country zoom and to rank search results. */
    val MAJOR: Set<String> = setOf(
        "NDLS", "DLI", "NZM", "ANVT", "GZB", "HWH", "SDAH", "CSMT", "LTT", "MMCT", "BDTS", "MAS", "MS", "SBC", "YPR", "SC", "HYB", "KCG",
        "BZA", "NGP", "ET", "BPL", "JHS", "CNB", "PRYJ", "DDU", "PNBE", "DNR", "LKO", "LJN", "GKP", "BSB", "ASN", "KGP", "BBS", "VSKP",
        "RJY", "KZJ", "WL", "GTL", "DMM", "ERS", "TVC", "CBE", "ED", "SA", "JTJ", "KPD", "RU", "AJJ", "PUNE", "DD", "MMR", "BSL", "AK",
        "NK", "BRC", "ADI", "ST", "RTM", "KOTA", "SWM", "JP", "AII", "MTJ", "AGC", "GWL", "TDL", "BKN", "BTI", "UMB", "LDH", "JUK", "JAT",
        "MB", "BE", "SRE", "MTC", "HW", "DDN", "KYN", "IGP", "MAO", "UBL", "GNT", "TPTY", "MDU", "TEN", "CAPE", "MAQ", "CLT", "SRR", "PGT",
        "RNC", "TATA", "BKSC", "DHN", "GAYA", "BJU", "MFP", "GHY", "NJP", "KIR", "MLDT", "BGP", "JBP", "KTE", "SGO", "R", "BSP", "DURG",
        "G", "VGLJ", "RKMP", "AYM", "PRRB", "BINA", "UJN", "INDB", "NAD", "ABR", "PNU", "BME", "JU", "JSM", "BKN", "HSR", "RE", "FZR", "ASR", "PTK", "SVDK", "KLK", "CDG",
    )

    /** Lower-case name with dots removed and "junction" written "jn", for matching what people type. */
    private fun norm(s: String): String = s.lowercase().replace(".", " ").replace(Regex("\\bjunction\\b"), "jn")
        .replace(Regex("\\b(railway station|railway|station|rly|stn)\\b"), " ").replace(Regex("\\s+"), " ").trim()

    private val nonPassenger = Regex("""\b(goods|cabin|panel|outer|holding line|yard|siding|block hut|marshal|sorting|coaching)\b""", RegexOption.IGNORE_CASE)
    private val bigName = Regex("""\b(jn|central|cantt|terminal|terminus|trm|city)\b""")

    @Volatile
    private var index: List<Pair<Info, String>>? = null

    private fun index(): List<Pair<Info, String>> = index ?: map.values
        .filter { !isCabin(it) && !nonPassenger.containsMatchIn(it.name) && it.code.all { c -> c.isLetterOrDigit() } && !it.code.startsWith("XX") }
        .map { it to norm(it.name) }
        .also { if (map.isNotEmpty()) index = it }

    /**
     * Stations for what the user typed: a code ("CNB", "ndls") or a name ("kanpur", "new delhi", "allahabad").
     * Best first: exact code, exact name, names starting with the text, codes starting with it, any word starting
     * with it, then names containing it. Among equals, big stations come first. Old names lead to the renamed station.
     */
    fun search(query: String, limit: Int = 30): List<Info> {
        val raw = query.trim()
        if (raw.isEmpty()) return emptyList()
        val code = raw.uppercase().replace(" ", "")
        val q = norm(raw)
        val best = HashMap<String, Pair<Info, Int>>()
        fun add(found: Info, score: Int) {
            val i = RENAMED[found.code]?.let { map[it.first] } ?: found
            val bonus = when {
                i.code in MAJOR -> 0
                bigName.containsMatchIn(norm(i.name)) -> 2
                else -> 5
            }
            val s = score * 10 + bonus
            val cur = best[i.code]
            if (cur == null || s < cur.second) best[i.code] = i to s
        }
        map[code]?.let { add(it, 0) }
        if (q.isNotEmpty()) for ((i, n) in index()) {
            val words = n.split(' ')
            val score = when {
                n == q -> 1
                n.startsWith("$q ") || (i.code in MAJOR && words.any { it == q }) -> 2
                n.startsWith(q) -> 3
                code.length in 2..5 && i.code.startsWith(code) -> 4
                words.any { it.startsWith(q) } -> 5
                // Letters inside a word ("coim-BA-tore" for "mba") only for longer queries, where they mean something.
                q.length >= 4 && n.contains(q) -> 6
                q.length >= 4 && n.replace(" ", "").contains(q.replace(" ", "")) -> 7
                else -> continue
            }
            add(i, score)
        }
        return best.values.sortedWith(compareBy({ it.second }, { it.first.name.length })).take(limit).map { it.first }
    }

    /**
     * The station for someone standing at (lat, lon): the nearest passenger station within 3 km,
     * else the nearest big station within 25 km, else simply the nearest one.
     */
    fun nearest(lat: Double, lon: Double): Info? {
        val here = lat to lon
        val around = index().map { it.first }.filter { it.code !in OLD_CODES && it.lat != null && it.lon != null && it.lat in (lat - 0.3)..(lat + 0.3) && it.lon in (lon - 0.3)..(lon + 0.3) }
            .map { it to km(here, it.lat!! to it.lon!!) }.sortedBy { it.second }
        around.firstOrNull { it.second <= 3.0 }?.let { return it.first }
        around.firstOrNull { (i, d) -> d <= 25.0 && (i.code in MAJOR || bigName.containsMatchIn(norm(i.name))) }?.let { return it.first }
        return around.firstOrNull()?.first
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

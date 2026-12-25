package com.livechart.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.PriorityQueue
import java.util.concurrent.TimeUnit
import kotlin.math.cos
import kotlin.math.sqrt

/** A point as (lat, lon). */
typealias LatLon = Pair<Double, Double>

enum class PathKind { Footbridge, Subway, Steps, Lift, Escalator, Footway, Platform }

data class LayoutPlatform(val label: String, val points: List<LatLon>, val closed: Boolean) {
    val centre: LatLon get() = points.map { it.first }.average() to points.map { it.second }.average()
    /** Platform numbers this one serves: "PF 2/3" -> [2, 3]. */
    val numbers: List<String> get() = Regex("""\d+[A-Z]?""").findAll(label.uppercase()).map { it.value }.toList()
}

data class LayoutPath(val kind: PathKind, val points: List<LatLon>, val name: String)

/** An entrance or exit. `main` = the station's main entrance. */
data class LayoutGate(val point: LatLon, val name: String, val kind: String, val main: Boolean)

/** Ticket office, toilets, water, parking, taxi, bus… */
data class LayoutPoi(val point: LatLon, val kind: String, val name: String)

data class StationLayout(
    val code: String,
    val centre: LatLon,
    val platforms: List<LayoutPlatform>,
    val paths: List<LayoutPath>,
    val gates: List<LayoutGate>,
    val pois: List<LayoutPoi>,
    val buildings: List<List<LatLon>>,
    val fetchedAt: Long,
) {
    val empty get() = platforms.isEmpty() && paths.isEmpty() && gates.isEmpty()
}

/** Where a walk starts or ends: anywhere on a platform, or one point (a gate, or the user's location). */
sealed interface Place {
    data class OnPlatform(val platform: LayoutPlatform) : Place
    data class At(val point: LatLon, val label: String) : Place
}

/** A walking route inside the station. */
data class LayoutRoute(val points: List<LatLon>, val metres: Int, val via: Set<PathKind>)

/**
 * Platforms, foot overbridges, subways, stairs, lifts, entrances, exits and facilities of a station, from OpenStreetMap
 * (the free map volunteers keep up to date; big stations are usually well mapped). Read through the Overpass API
 * once and kept on the phone for 30 days.
 */
object StationLayouts {
    private const val KEEP_MS = 30L * 24 * 3600_000L
    private val ENDPOINTS = listOf("https://overpass-api.de/api/interpreter", "https://overpass.kumi.systems/api/interpreter")
    private val http by lazy { OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).callTimeout(50, TimeUnit.SECONDS).build() }

    private fun file(ctx: Context, code: String) = File(File(ctx.filesDir, "layouts").apply { mkdirs() }, "${code.uppercase().replace(Regex("[^A-Z0-9]"), "_")}.json")

    private fun query(lat: Double, lon: Double): String {
        val a = "(around:700,$lat,$lon)"
        val b = "(around:450,$lat,$lon)"
        return """
            [out:json][timeout:30];
            (
              way["railway"="platform"]$a; relation["railway"="platform"]$a;
              way["public_transport"="platform"]["train"="yes"]$a;
              way["highway"="footway"]["bridge"]$a; way["highway"="footway"]["tunnel"]$a;
              way["highway"="steps"]$b; way["highway"="footway"]$b; way["highway"="pedestrian"]$b;
              way["highway"="elevator"]$b; node["highway"="elevator"]$b;
              way["conveying"]$b;
              node["railway"="subway_entrance"]$a; node["railway"="train_station_entrance"]$a; node["entrance"]$b;
              way["building"="train_station"]$a; way["railway"="station"]$a; way["building"]["railway"="station"]$a;
              node["shop"="ticket"]$b; node["amenity"="ticket_office"]$b; node["railway"="ticket_office"]$b;
              node["amenity"="toilets"]$b; node["amenity"="drinking_water"]$b; node["amenity"="atm"]$b;
              node["amenity"="parking"]$b; way["amenity"="parking"]$b; node["amenity"="taxi"]$b; node["amenity"="bus_station"]$a;
              node["amenity"="waiting_room"]$b; node["amenity"="restaurant"]$b; node["amenity"="fast_food"]$b; node["amenity"="cafe"]$b;
              node["amenity"="police"]$b; node["office"="tourism"]$b; node["tourism"="information"]$b;
            );
            out tags geom;
        """.trimIndent()
    }

    suspend fun get(ctx: Context, code: String, force: Boolean = false): StationLayout? {
        val f = file(ctx, code)
        if (!force && f.exists() && (System.currentTimeMillis() - f.lastModified() < KEEP_MS || !Net.online(ctx))) {
            safely { return parse(code, JSONObject(withContext(Dispatchers.IO) { f.readText() }), f.lastModified()) }
        }
        val c = StationDb.latLon(code) ?: return null
        val body = withContext(Dispatchers.IO) {
            var out: String? = null
            for (url in ENDPOINTS) {
                out = safely {
                    http.newCall(Request.Builder().url(url).header("User-Agent", "Livechart Android").post(FormBody.Builder().add("data", query(c.first, c.second)).build()).build())
                        .execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
                }.getOrNull()
                if (out != null && out.trimStart().startsWith("{")) break
                out = null
            }
            out
        } ?: return if (f.exists()) safely { parse(code, JSONObject(f.readText()), f.lastModified()) }.getOrNull()
        else throw IrctcException("Could not reach the map server. Check your internet connection.")
        // Parsed (off the main thread) before it is kept: an error page or cut-off reply never replaces a good copy.
        val parsed = withContext(Dispatchers.Default) {
            safely { JSONObject(body).takeIf { it.has("elements") }?.let { parse(code, it, System.currentTimeMillis()) } }.getOrNull()
        } ?: return if (f.exists()) safely { parse(code, JSONObject(withContext(Dispatchers.IO) { f.readText() }), f.lastModified()) }.getOrNull()
        else throw IrctcException("The map server sent an unreadable reply. Try again in a minute.")
        withContext(Dispatchers.IO) { safely { writeAtomically(f, body) } }
        return parsed
    }

    internal fun parse(code: String, o: JSONObject, at: Long): StationLayout {
        val els = o.optJSONArray("elements") ?: JSONArray()
        val platforms = ArrayList<LayoutPlatform>()
        val paths = ArrayList<LayoutPath>()
        val gates = ArrayList<LayoutGate>()
        val pois = ArrayList<LayoutPoi>()
        val buildings = ArrayList<List<LatLon>>()
        // Doors tagged only "entrance" may belong to shops near the station; kept only when next to the station.
        val looseGates = ArrayList<LayoutGate>()
        fun geom(e: JSONObject): List<LatLon> {
            e.optJSONArray("geometry")?.let { g -> return (0 until g.length()).mapNotNull { g.optJSONObject(it) }.map { it.getDouble("lat") to it.getDouble("lon") } }
            // Relations carry their outline in the members.
            val m = e.optJSONArray("members") ?: return emptyList()
            return (0 until m.length()).mapNotNull { m.optJSONObject(it) }.filter { it.optString("role") != "inner" }.flatMap { geom(it) }
        }
        for (i in 0 until els.length()) {
            val e = els.optJSONObject(i) ?: continue
            val tags = e.optJSONObject("tags") ?: JSONObject()
            fun tag(k: String) = tags.optString(k).trim()
            val type = e.optString("type")
            val point = if (type == "node") e.optDouble("lat") to e.optDouble("lon") else null
            val pts = if (point != null) listOf(point) else geom(e)
            if (pts.isEmpty()) continue
            val name = tag("name:en").ifEmpty { tag("name") }
            when {
                tag("railway") == "platform" || (tag("public_transport") == "platform" && tag("train") == "yes") -> {
                    val ref = tag("ref").ifEmpty { tag("local_ref") }.ifEmpty { Regex("""(?i)platform\s*(?:no\.?\s*)?([\d/;,&\sA-Z-]+)""").find(name)?.groupValues?.get(1)?.trim().orEmpty() }
                    val label = if (ref.isNotEmpty()) "PF " + ref.replace(";", "/").replace(",", "/").replace(" ", "") else name.ifEmpty { "Platform" }
                    platforms += LayoutPlatform(label, pts, pts.size > 2 && pts.first() == pts.last())
                }
                tag("highway") == "elevator" -> if (point != null) pois += LayoutPoi(point, "lift", name) else paths += LayoutPath(PathKind.Lift, pts, name)
                tag("conveying").isNotEmpty() -> paths += LayoutPath(PathKind.Escalator, pts, name)
                tag("highway") == "steps" -> paths += LayoutPath(PathKind.Steps, pts, name)
                tag("highway") in setOf("footway", "pedestrian") -> paths += LayoutPath(
                    when { tag("bridge").isNotEmpty() && tag("bridge") != "no" -> PathKind.Footbridge; tag("tunnel").isNotEmpty() && tag("tunnel") != "no" -> PathKind.Subway; else -> PathKind.Footway },
                    pts, name,
                )
                tag("railway") in setOf("subway_entrance", "train_station_entrance") || tag("entrance").isNotEmpty() -> if (point != null) {
                    val ent = tag("entrance")
                    if (ent == "emergency" || ent == "service" || ent == "staircase" || ent == "home") continue
                    val railwayGate = tag("railway").isNotEmpty() || tag("public_transport").isNotEmpty() || ent == "main"
                    gates += LayoutGate(point, name.ifEmpty { tag("ref") }, if (ent == "exit") "exit" else if (ent == "entrance") "entry" else "both", ent == "main")
                    if (!railwayGate) looseGates += gates.last()
                }
                tag("building") == "train_station" || tag("railway") == "station" -> if (pts.size > 2) buildings += pts
                else -> {
                    val kind = when {
                        tag("shop") == "ticket" || tag("amenity") == "ticket_office" || tag("railway") == "ticket_office" -> "ticket"
                        tag("amenity").isNotEmpty() -> tag("amenity")
                        tag("tourism") == "information" || tag("office") == "tourism" -> "info"
                        else -> null
                    } ?: continue
                    pois += LayoutPoi(point ?: (pts.map { it.first }.average() to pts.map { it.second }.average()), kind, name)
                }
            }
        }
        gates.removeAll { g -> g in looseGates && buildings.none { b -> b.any { metres(it, g.point) < 40 } } && platforms.none { pf -> pf.points.any { metres(it, g.point) < 60 } } }
        // Ordinary footways far from every platform are streets around the station, not station paths.
        val near = paths.filter { p -> p.kind != PathKind.Footway || platforms.any { pf -> p.points.any { a -> pf.points.any { b -> metres(a, b) < 120 } } } }
        val centre = StationDb.latLon(code) ?: platforms.firstOrNull()?.centre ?: (0.0 to 0.0)
        return StationLayout(code.uppercase(), centre, platforms.sortedWith(compareBy({ it.numbers.firstOrNull()?.filter(Char::isDigit)?.toIntOrNull() ?: 999 }, { it.label })), near, gates, pois, buildings, at)
    }

    fun metres(a: LatLon, b: LatLon): Double {
        val k = 111_320.0
        val dx = (b.second - a.second) * k * cos(Math.toRadians((a.first + b.first) / 2))
        val dy = (b.first - a.first) * k
        return sqrt(dx * dx + dy * dy)
    }

    /** Distance from `p` to the segment a-b, in metres. */
    private fun toSegment(p: LatLon, a: LatLon, b: LatLon): Double {
        val k = 111_320.0
        val c = cos(Math.toRadians(p.first))
        val ax = (a.second - p.second) * k * c; val ay = (a.first - p.first) * k
        val bx = (b.second - p.second) * k * c; val by = (b.first - p.first) * k
        val dx = bx - ax; val dy = by - ay
        val len = dx * dx + dy * dy
        val t = if (len == 0.0) 0.0 else (-(ax * dx + ay * dy) / len).coerceIn(0.0, 1.0)
        val x = ax + t * dx; val y = ay + t * dy
        return sqrt(x * x + y * y)
    }

    fun distanceToPlatform(p: LatLon, pf: LayoutPlatform): Double =
        if (pf.points.size == 1) metres(p, pf.points[0]) else pf.points.zipWithNext().minOf { (a, b) -> toSegment(p, a, b) }

    /**
     * Where a coach stops along a platform. The engine is at the end facing `towards` (the next station), and
     * `frac` is the coach's place along the train (0 = by the engine). Approximate: trains do not always stop centred.
     */
    fun coachPoint(pf: LayoutPlatform, frac: Float, towards: LatLon): LatLon? {
        // The longest straight line through the platform: its two far ends.
        val pts = pf.points.distinct()
        if (pts.size < 2) return null
        var a = pts[0]; var b = pts[1]; var best = 0.0
        for (i in pts.indices) for (j in i + 1 until pts.size) { val d = metres(pts[i], pts[j]); if (d > best) { best = d; a = pts[i]; b = pts[j] } }
        if (best < 40) return null
        val (front, rear) = if (metres(a, towards) <= metres(b, towards)) a to b else b to a
        // Trains rarely fill the platform end to end: assume the train covers 90% of it.
        val f = 0.05 + 0.9 * frac
        return (front.first + (rear.first - front.first) * f) to (front.second + (rear.second - front.second) * f)
    }

    /** Stairs, bridges, subways, lifts and gates near a point, nearest first: (kind, name, metres, point). */
    fun accessNear(l: StationLayout, p: LatLon, max: Double = 250.0): List<Triple<PathKind?, String, Pair<Int, LatLon>>> {
        val out = ArrayList<Triple<PathKind?, String, Pair<Int, LatLon>>>()
        l.paths.filter { it.kind in setOf(PathKind.Footbridge, PathKind.Subway, PathKind.Steps, PathKind.Lift, PathKind.Escalator) }.forEach { path ->
            val q = path.points.minByOrNull { metres(it, p) } ?: return@forEach
            val d = metres(q, p)
            if (d <= max) out += Triple(path.kind, path.name, d.toInt() to q)
        }
        l.pois.filter { it.kind == "lift" }.forEach { x -> val d = metres(x.point, p); if (d <= max) out += Triple(PathKind.Lift, x.name, d.toInt() to x.point) }
        l.gates.forEach { g -> val d = metres(g.point, p); if (d <= max) out += Triple(null, g.name.ifEmpty { if (g.kind == "exit") "Exit" else "Entrance" }, d.toInt() to g.point) }
        // The nearest of each kind of way (bridge, subway, stairs, lift), plus the two nearest gates.
        val sorted = out.sortedBy { it.third.first }
        val ways = sorted.filter { it.first != null }.distinctBy { it.first }
        val gates = sorted.filter { it.first == null }.take(2)
        return (ways + gates).sortedBy { it.third.first }.take(5)
    }

    /** The platform serving number `no` ("5" finds "PF 4/5"). */
    fun platformFor(l: StationLayout, no: String): LayoutPlatform? {
        val n = no.trim().uppercase().removePrefix("PF").trim()
        return l.platforms.firstOrNull { n in it.numbers } ?: l.platforms.firstOrNull { it.numbers.any { x -> x.filter(Char::isDigit) == n.filter(Char::isDigit) } }
    }

    /**
     * Shortest walk between two places: over the mapped footways, foot overbridges, subways, stairs and the platforms
     * themselves. Ways whose ends lie within 12 m of each other are taken as joined (maps often leave tiny gaps).
     * Null when the two places are not connected on the map.
     */
    fun route(l: StationLayout, from: Place, to: Place): LayoutRoute? {
        data class Node(val p: LatLon, val kind: PathKind)
        val nodes = ArrayList<Node>()
        val edges = HashMap<Int, MutableList<Pair<Int, Double>>>()
        fun link(a: Int, b: Int, w: Double) { edges.getOrPut(a) { ArrayList() }.add(b to w); edges.getOrPut(b) { ArrayList() }.add(a to w) }
        fun addLine(pts: List<LatLon>, kind: PathKind) {
            val weight = when (kind) { PathKind.Steps -> 1.6; PathKind.Escalator, PathKind.Lift -> 1.2; else -> 1.0 }
            var prev = -1
            // Long straight edges get extra points every 8 m, so a bridge crossing the middle of a platform is joined to it.
            val dense = ArrayList<LatLon>()
            pts.zipWithNext().forEach { (a, b) ->
                val d = metres(a, b); val n = (d / 8).toInt().coerceAtLeast(1)
                for (k in 0 until n) dense += (a.first + (b.first - a.first) * k / n) to (a.second + (b.second - a.second) * k / n)
            }
            pts.lastOrNull()?.let { dense += it }
            dense.forEach { p ->
                val i = nodes.size; nodes += Node(p, kind)
                if (prev >= 0) link(prev, i, metres(nodes[prev].p, p) * weight)
                prev = i
            }
        }
        l.platforms.forEach { addLine(it.points, PathKind.Platform) }
        l.paths.forEach { addLine(it.points, it.kind) }
        if (nodes.size < 2) return null
        // Join ways that touch (grid of ~15 m cells keeps this fast).
        val cell = 0.00015
        val grid = HashMap<Pair<Int, Int>, MutableList<Int>>()
        nodes.forEachIndexed { i, n -> grid.getOrPut((n.p.first / cell).toInt() to (n.p.second / cell).toInt()) { ArrayList() }.add(i) }
        nodes.forEachIndexed { i, n ->
            val cx = (n.p.first / cell).toInt(); val cy = (n.p.second / cell).toInt()
            for (dx in -1..1) for (dy in -1..1) grid[cx + dx to cy + dy]?.forEach { j ->
                if (j > i) { val d = metres(n.p, nodes[j].p); if (d < 12) link(i, j, d + 2) }
            }
        }
        // A platform: every point on it is a start (or goal). A gate or "me": the nearest point within 80 m.
        fun members(pl: Place): Set<Int> = when (pl) {
            is Place.OnPlatform -> nodes.indices.filter { distanceToPlatform(nodes[it].p, pl.platform) < 8 }.toSet()
            is Place.At -> nodes.indices.minByOrNull { metres(nodes[it].p, pl.point) }?.takeIf { metres(nodes[it].p, pl.point) < 80 }?.let { setOf(it) } ?: emptySet()
        }
        val starts = members(from)
        val goals = members(to)
        if (starts.isEmpty() || goals.isEmpty()) return null
        val dist = DoubleArray(nodes.size) { Double.MAX_VALUE }
        val back = IntArray(nodes.size) { -1 }
        val pq = PriorityQueue<Pair<Int, Double>>(compareBy { it.second })
        starts.forEach { dist[it] = 0.0; pq += it to 0.0 }
        var e = -1
        while (pq.isNotEmpty()) {
            val (u, du) = pq.poll()!!
            if (du > dist[u]) continue
            if (u in goals) { e = u; break }
            edges[u]?.forEach { (v, w) -> if (du + w < dist[v]) { dist[v] = du + w; back[v] = u; pq += v to dist[v] } }
        }
        if (e < 0) return null
        val path = ArrayList<Int>()
        var x = e
        while (x >= 0) { path += x; x = back[x] }
        path.reverse()
        val pts = path.map { nodes[it].p }
        val metres = pts.zipWithNext().sumOf { (a, b) -> metres(a, b) }.toInt()
        return LayoutRoute(pts, metres, path.map { nodes[it].kind }.toSet())
    }
}

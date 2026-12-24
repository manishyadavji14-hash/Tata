package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.livechart.app.data.LayoutGate
import com.livechart.app.data.LayoutPlatform
import com.livechart.app.data.LayoutRoute
import com.livechart.app.data.LatLon
import com.livechart.app.data.PathKind
import com.livechart.app.data.Place
import com.livechart.app.data.StationDb
import com.livechart.app.data.StationLayout
import com.livechart.app.data.StationLayouts
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline
import java.io.File

private fun pathColor(k: PathKind): Int = when (k) {
    PathKind.Footbridge -> 0xFF7A3FD8.toInt()
    PathKind.Subway -> 0xFF8D5524.toInt()
    PathKind.Steps -> 0xFFEA6A25.toInt()
    PathKind.Escalator, PathKind.Lift -> 0xFF0E9F9A.toInt()
    PathKind.Footway -> 0xFF8A93A6.toInt()
    PathKind.Platform -> 0xFF2F5BEA.toInt()
}

private fun poiEmoji(kind: String) = when (kind) {
    "ticket" -> "🎫"; "toilets" -> "🚻"; "drinking_water" -> "🚰"; "atm" -> "🏧"; "parking" -> "🅿️"; "taxi" -> "🚕"
    "bus_station" -> "🚌"; "waiting_room" -> "🪑"; "restaurant", "fast_food", "cafe" -> "🍽️"; "police" -> "👮"; "info" -> "ℹ️"; "lift" -> "🛗"
    else -> "📍"
}

private val labelCache = HashMap<String, BitmapDrawable>()

/** A rounded label ("PF 3", "🚪 Gate 2") drawn as a map marker. */
private fun label(ctx: Context, text: String, bg: Int, big: Boolean = false): BitmapDrawable {
    val key = "$text|$bg|$big"
    labelCache[key]?.let { return it }
    val d = ctx.resources.displayMetrics.density
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; textSize = (if (big) 14f else 12f) * d }
    val w = (p.measureText(text) + 14 * d).toInt(); val h = ((if (big) 26f else 22f) * d).toInt()
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val cv = android.graphics.Canvas(bmp)
    p.color = bg
    cv.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), h / 2f, h / 2f, p)
    p.color = android.graphics.Color.WHITE
    cv.drawText(text, 7 * d, h / 2f + p.textSize * 0.36f, p)
    return BitmapDrawable(ctx.resources, bmp).also { labelCache[key] = it }
}

/** A start or end for "Find my way", with its name. */
private data class Choice(val place: Place, val title: String, val emoji: String)

/**
 * The station from above: numbered platforms, foot overbridges, subways, stairs, lifts, entrances and exits and
 * facilities, with "Find my way" from a gate (or where you are) to a platform, or between platforms.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StationLayoutScreen(nav: MainViewModel, route: Route.StationLayout) {
    val ctx = LocalContext.current
    remember {
        val c = Configuration.getInstance()
        c.userAgentValue = ctx.packageName
        c.osmdroidBasePath = File(ctx.filesDir, "osmdroid").apply { mkdirs() }
        c.osmdroidTileCache = File(ctx.cacheDir, "osmdroid-tiles").apply { mkdirs() }
        StationDb.init(ctx)
    }
    var layout by remember { mutableStateOf<StationLayout?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(route.code, reload) {
        loading = true; error = null
        try { layout = StationLayouts.get(ctx, route.code, force = reload > 0) } catch (e: Exception) { e.rethrowIfCancelled(); error = e.message } finally { loading = false }
    }
    var me by remember { mutableStateOf<LatLon?>(null) }
    val locate = rememberLocationEnabler()
    var from by remember { mutableStateOf<Choice?>(null) }
    var to by remember { mutableStateOf<Choice?>(null) }
    var picking by remember { mutableStateOf<String?>(null) }
    var way by remember { mutableStateOf<LayoutRoute?>(null) }
    var noWay by remember { mutableStateOf(false) }
    var focusPf by remember { mutableStateOf<LayoutPlatform?>(null) }
    var satellite by rememberSaveable { mutableStateOf(false) }
    var panelOpen by rememberSaveable { mutableStateOf(true) }

    val l = layout
    // The user's coach on its platform (from a seat, a PNR or the next-journey card).
    val coachAt = remember(l, route.platform, route.coachFrac, route.towards) {
        val x = l ?: return@remember null
        val pf = route.platform?.let { StationLayouts.platformFor(x, it) } ?: return@remember null
        val frac = route.coachFrac ?: return@remember null
        val tw = route.towards?.let { StationDb.latLon(it) } ?: return@remember null
        StationLayouts.coachPoint(pf, frac, tw)
    }
    val access = remember(l, coachAt) { if (l != null && coachAt != null) StationLayouts.accessNear(l, coachAt) else emptyList() }
    val choices = remember(l, me, coachAt) {
        if (l == null) emptyList() else buildList {
            coachAt?.let { add(Choice(Place.At(it, "Coach"), "Your coach" + (route.coach?.let { c -> " ($c)" } ?: ""), "🚃")) }
            me?.let { add(Choice(Place.At(it, "Me"), "My location", "📍")) }
            l.gates.sortedByDescending { it.main }.forEach { g ->
                val n = g.name.ifEmpty { if (g.main) "Main entrance" else when (g.kind) { "exit" -> "Exit"; "entry" -> "Entrance"; else -> "Entrance / exit" } }
                add(Choice(Place.At(g.point, n), n, if (g.kind == "exit") "🚪" else "🚶"))
            }
            l.platforms.forEach { add(Choice(Place.OnPlatform(it), it.label, "🚉")) }
        }
    }
    // Opened for a train's platform: start at the main entrance, or where the user is when they are at the station.
    LaunchedEffect(l, route.platform) {
        val x = l ?: return@LaunchedEffect
        val pf = route.platform?.let { StationLayouts.platformFor(x, it) }
        if (pf != null && to == null) { to = Choice(Place.OnPlatform(pf), pf.label, "🚉"); focusPf = pf }
        // With a coach: from your coach to the nearest exit (for arriving), else from the entrance or you to the platform.
        if (coachAt != null && from == null) {
            from = choices.firstOrNull { it.emoji == "🚃" }
            to = choices.firstOrNull { it.emoji == "🚶" || it.emoji == "🚪" } ?: to
        }
        if (from == null) from = choices.firstOrNull { it.title == "My location" } ?: choices.firstOrNull { it.place is Place.At }
    }
    LaunchedEffect(from, to) {
        val a = from?.place; val b = to?.place; val x = l
        way = null; noWay = false
        if (a != null && b != null && x != null && a != b) {
            way = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { StationLayouts.route(x, a, b) }
            noWay = way == null
        }
    }

    val mapView = remember {
        MapView(ctx).apply {
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            minZoomLevel = 12.0; maxZoomLevel = 20.0
            controller.setZoom(17.3)
            StationDb.latLon(route.code)?.let { controller.setCenter(GeoPoint(it.first, it.second)) }
        }
    }
    DisposableEffect(Unit) { mapView.onResume(); onDispose { mapView.onPause(); mapView.onDetach() } }
    LaunchedEffect(l, way, focusPf, satellite, me, coachAt) {
        val mv = mapView
        mv.setTileSource(if (satellite) SATELLITE_TILES else TileSourceFactory.MAPNIK)
        mv.overlays.clear()
        val x = l ?: return@LaunchedEffect
        x.buildings.forEach { b ->
            mv.overlays.add(Polygon(mv).apply { points = b.map { GeoPoint(it.first, it.second) }; fillPaint.color = 0x33607D8B; outlinePaint.color = 0x88607D8B.toInt(); outlinePaint.strokeWidth = 2f; infoWindow = null })
        }
        x.platforms.forEach { pf ->
            val on = pf == focusPf || (to?.place as? Place.OnPlatform)?.platform == pf || (from?.place as? Place.OnPlatform)?.platform == pf
            val col = if (on) 0xFFEA6A25.toInt() else 0xFF2F5BEA.toInt()
            if (pf.closed) mv.overlays.add(Polygon(mv).apply {
                points = pf.points.map { GeoPoint(it.first, it.second) }
                fillPaint.color = (col and 0x00FFFFFF) or 0x66000000; outlinePaint.color = col; outlinePaint.strokeWidth = 3f; infoWindow = null
            }) else mv.overlays.add(Polyline(mv).apply { setPoints(pf.points.map { GeoPoint(it.first, it.second) }); outlinePaint.color = col; outlinePaint.strokeWidth = 14f; infoWindow = null })
        }
        x.paths.sortedBy { it.kind == PathKind.Footway }.reversed().forEach { p ->
            mv.overlays.add(Polyline(mv).apply {
                setPoints(p.points.map { GeoPoint(it.first, it.second) })
                outlinePaint.color = pathColor(p.kind)
                outlinePaint.strokeWidth = when (p.kind) { PathKind.Footbridge, PathKind.Subway -> 11f; PathKind.Footway -> 4f; else -> 8f }
                if (p.kind == PathKind.Subway) outlinePaint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(20f, 12f), 0f)
                infoWindow = null
            })
        }
        way?.let { w ->
            mv.overlays.add(Polyline(mv).apply { setPoints(w.points.map { GeoPoint(it.first, it.second) }); outlinePaint.color = 0xCCFFFFFF.toInt(); outlinePaint.strokeWidth = 18f })
            mv.overlays.add(Polyline(mv).apply {
                setPoints(w.points.map { GeoPoint(it.first, it.second) }); outlinePaint.color = 0xFF1E9E66.toInt(); outlinePaint.strokeWidth = 11f
                outlinePaint.strokeCap = Paint.Cap.ROUND
            })
        }
        x.platforms.forEach { pf ->
            mv.overlays.add(Marker(mv).apply {
                position = GeoPoint(pf.centre.first, pf.centre.second); icon = label(ctx, pf.label, if (pf == focusPf) 0xFFEA6A25.toInt() else 0xFF1F3C88.toInt(), big = true)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER); infoWindow = null
                setOnMarkerClickListener { _, _ -> focusPf = pf; true }
            })
        }
        x.gates.forEach { g ->
            val text = (if (g.kind == "exit") "🚪 " else "🚶 ") + g.name.ifEmpty { if (g.main) "Main entrance" else if (g.kind == "exit") "Exit" else "Entry" }
            mv.overlays.add(Marker(mv).apply {
                position = GeoPoint(g.point.first, g.point.second)
                icon = label(ctx, text, if (g.kind == "exit") 0xFFD64545.toInt() else 0xFF1E9E66.toInt())
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM); infoWindow = null
            })
        }
        x.pois.forEach { p ->
            mv.overlays.add(Marker(mv).apply {
                position = GeoPoint(p.point.first, p.point.second); icon = label(ctx, poiEmoji(p.kind), 0xCC10172A.toInt())
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER); title = p.name.ifEmpty { p.kind }; snippet = null
            })
        }
        me?.let { m -> mv.overlays.add(Marker(mv).apply { position = GeoPoint(m.first, m.second); icon = label(ctx, "● " + "Me", 0xFF2962FF.toInt()); infoWindow = null }) }
        coachAt?.let { c ->
            mv.overlays.add(Marker(mv).apply {
                position = GeoPoint(c.first, c.second); icon = label(ctx, "🚃 " + (route.coach ?: "Coach"), 0xFFEA6A25.toInt(), big = true)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM); infoWindow = null
            })
        }
        mv.invalidate()
    }
    LaunchedEffect(focusPf, coachAt) {
        val c = coachAt
        if (c != null) mapView.controller.animateTo(GeoPoint(c.first, c.second), 18.5, 500L)
        else focusPf?.let { mapView.controller.animateTo(GeoPoint(it.centre.first, it.centre.second), 18.0, 500L) }
    }
    LaunchedEffect(way) { way?.takeIf { it.points.size > 1 }?.let { w ->
        safely { mapView.zoomToBoundingBox(org.osmdroid.util.BoundingBox.fromGeoPoints(w.points.map { GeoPoint(it.first, it.second) }).increaseByScale(1.5f), true, 80) }
    } }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        GradientTopBar(t("Station layout"), "${route.code} · ${(StationDb.name(route.code) ?: route.name).toTitleCase()}", onBack = { nav.back() }) {
            IconButton(onClick = { satellite = !satellite }) { Icon(if (satellite) Icons.Default.Map else Icons.Default.Satellite, t("Satellite")) }
            IconButton(onClick = { reload++ }, enabled = !loading) { Icon(Icons.Default.Refresh, t("Refresh")) }
        }
        Box(Modifier.weight(1f)) {
            AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
            if (loading) Surface(Modifier.align(Alignment.TopCenter).padding(10.dp), shape = RoundedCornerShape(50), shadowElevation = 4.dp) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)); Text(t("Loading the station map…"), style = MaterialTheme.typography.labelMedium)
                }
            }
            // Platforms as chips along the top: one tap shows that platform.
            if (l != null && l.platforms.isNotEmpty()) Row(Modifier.align(Alignment.TopStart).fillMaxWidth().horizontalScroll(rememberScrollState()).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                l.platforms.forEach { pf ->
                    Surface(onClick = { focusPf = pf }, shape = RoundedCornerShape(50), shadowElevation = 3.dp, color = if (pf == focusPf) Brand.peach else MaterialTheme.colorScheme.surface) {
                        Text(pf.label, Modifier.padding(horizontal = 10.dp, vertical = 5.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                            color = if (pf == focusPf) Color.White else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
            Column(Modifier.align(Alignment.CenterEnd).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallFloatingActionButton(onClick = { mapView.controller.zoomIn() }) { Icon(Icons.Default.Add, t("Zoom in")) }
                SmallFloatingActionButton(onClick = { mapView.controller.zoomOut() }) { Icon(Icons.Default.Remove, t("Zoom out")) }
                SmallFloatingActionButton(onClick = {
                    locate.request { ok ->
                        if (!ok) return@request
                        com.google.android.gms.location.LocationServices.getFusedLocationProviderClient(ctx)
                            .getCurrentLocation(com.google.android.gms.location.Priority.PRIORITY_HIGH_ACCURACY, null)
                            .addOnSuccessListener { loc ->
                                if (loc == null) return@addOnSuccessListener
                                val p = loc.latitude to loc.longitude
                                me = p
                                mapView.controller.animateTo(GeoPoint(p.first, p.second), 18.0, 500L)
                                if (from == null || from?.title == "My location") from = Choice(Place.At(p, "Me"), "My location", "📍")
                            }
                    }
                }) { Icon(Icons.Default.MyLocation, t("My location")) }
            }
        }
        // Bottom panel: find my way, and the key.
        Surface(shadowElevation = 10.dp, color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { panelOpen = !panelOpen }, verticalAlignment = Alignment.CenterVertically) {
                    Text("🧭 " + t("Find my way"), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Icon(if (panelOpen) Icons.Default.ExpandMore else Icons.Default.ExpandLess, null)
                }
                when {
                    error != null && l == null -> Text(t(error!!), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    l != null && l.empty -> Text(t("This station is not mapped in detail on OpenStreetMap yet, so platforms and gates cannot be shown. Follow the station signs or ask at the enquiry counter."), style = MaterialTheme.typography.bodySmall)
                    l != null && panelOpen -> {
                        // Where the coach stops, and the nearest way up, down or out.
                        if (route.coach != null) {
                            val frac = route.coachFrac
                            val zone = when { frac == null -> null; frac < 0.34f -> t("front (engine end)"); frac < 0.67f -> t("middle"); else -> t("rear") }
                            Surface(color = soft(Brand.peach, 0.12f), shape = RoundedCornerShape(12.dp)) {
                                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        if (coachAt != null) "🚃 " + t("{0} stops near the {1} of {2}").withArgs(route.coach, zone.orEmpty(), route.platform?.let { "PF $it" } ?: t("the platform"))
                                        else "🚃 " + t("{0}: position on the platform not known (platform or coach order missing)").withArgs(route.coach),
                                        fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium,
                                    )
                                    val hi = LocalHindi.current
                                    if (access.isNotEmpty()) Text(t("Nearest") + ": " + access.joinToString(" · ") { (k, n, d) ->
                                        fun tt(x: String) = Lang.t(hi, x)
                                        val what = when (k) { PathKind.Footbridge -> tt("foot overbridge"); PathKind.Subway -> tt("subway"); PathKind.Steps -> tt("stairs"); PathKind.Lift -> tt("lift"); PathKind.Escalator -> tt("escalator"); else -> n.ifEmpty { tt("Exit") } }
                                        "$what ${d.first} m"
                                    }, style = MaterialTheme.typography.labelMedium)
                                    if (coachAt != null) Text(t("Approximate: trains do not always stop in the same place. Check the coach display on the platform."),
                                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PlaceButton(t("From"), from, Modifier.weight(1f)) { picking = "from" }
                            IconButton(onClick = { val a = from; from = to; to = a }) { Icon(Icons.Default.SwapHoriz, t("Swap")) }
                            PlaceButton(t("To"), to, Modifier.weight(1f)) { picking = "to" }
                        }
                        val w = way
                        when {
                            w != null -> {
                                val mins = (w.metres / 70.0).let { kotlin.math.ceil(it).toInt().coerceAtLeast(1) }
                                val via = w.via.mapNotNull { k ->
                                    when (k) { PathKind.Footbridge -> t("foot overbridge"); PathKind.Subway -> t("subway"); PathKind.Steps -> t("stairs"); PathKind.Escalator -> t("escalator"); PathKind.Lift -> t("lift"); else -> null }
                                }
                                Surface(color = soft(Brand.green, 0.12f), shape = RoundedCornerShape(12.dp)) {
                                    Text(
                                        t("About {0} m · {1} min walk").withArgs("${(w.metres + 5) / 10 * 10}", "$mins") + if (via.isNotEmpty()) " · " + t("via {0}").withArgs(via.joinToString(", ")) else "",
                                        Modifier.fillMaxWidth().padding(10.dp), fontWeight = FontWeight.SemiBold, color = Brand.green,
                                    )
                                }
                            }
                            noWay -> Text(t("The map has no connected walkway between these two places. Use the nearest foot overbridge shown in purple, or ask station staff."),
                                style = MaterialTheme.typography.bodySmall, color = Brand.amber)
                        }
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            KeyItem(Color(0xFF2F5BEA), t("Platform")); KeyItem(Color(pathColor(PathKind.Footbridge)), t("Foot overbridge"))
                            KeyItem(Color(pathColor(PathKind.Subway)), t("Subway")); KeyItem(Color(pathColor(PathKind.Steps)), t("Stairs"))
                            KeyItem(Color(pathColor(PathKind.Lift)), t("Lift / escalator")); KeyItem(Color(0xFF1E9E66), t("Entry / your way")); KeyItem(Color(0xFFD64545), t("Exit"))
                        }
                        Text(t("Map from OpenStreetMap volunteers, so some stations are incomplete. Always follow station signs."), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    picking?.let { which ->
        AlertDialog(
            onDismissRequest = { picking = null },
            title = { Text(if (which == "from") t("From") else t("To")) },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(choices) { c ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable {
                            if (which == "from") from = c else to = c
                            (c.place as? Place.OnPlatform)?.let { focusPf = it.platform }
                            picking = null
                        }.padding(vertical = 10.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(c.emoji); Spacer(Modifier.width(10.dp)); Text(t(c.title), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (me == null) item { Text(t("Tap the location button on the map to start from where you are."), style = MaterialTheme.typography.labelSmall) }
                }
            },
            confirmButton = { TextButton(onClick = { picking = null }) { Text(t("Close")) } },
        )
    }
}


@Composable
private fun PlaceButton(hint: String, c: Choice?, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = modifier) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(c?.let { "${it.emoji} ${t(it.title)}" } ?: t("Choose"), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun KeyItem(c: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 14.dp, height = 6.dp).background(c, RoundedCornerShape(3.dp)))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

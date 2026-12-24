package com.livechart.app.ui

import com.livechart.app.data.rethrowIfCancelled
import com.livechart.app.data.safely
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as ACanvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.livechart.app.data.NtesStation
import com.livechart.app.data.RecentSearch
import com.livechart.app.data.StationDb
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.TilesOverlay
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import java.io.File

/** Esri World Imagery uses z/y/x tile order. */
internal val SATELLITE_TILES = object : OnlineTileSourceBase(
    "EsriWorldImagery", 0, 19, 256, ".jpg",
    arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/"),
    "Imagery © Esri, Maxar, Earthstar Geographics",
) {
    override fun getTileURLString(index: Long): String =
        baseUrl + MapTileIndex.getZoom(index) + "/" + MapTileIndex.getY(index) + "/" + MapTileIndex.getX(index)
}

private val RAILWAYS = XYTileSource(
    "OpenRailwayMap", 2, 19, 256, ".png",
    arrayOf("https://a.tiles.openrailwaymap.org/standard/", "https://b.tiles.openrailwaymap.org/standard/", "https://c.tiles.openrailwaymap.org/standard/"),
    "© OpenRailwayMap, © OpenStreetMap contributors",
)

private fun initOsm(ctx: Context) {
    val c = Configuration.getInstance()
    c.userAgentValue = ctx.packageName
    c.osmdroidBasePath = File(ctx.filesDir, "osmdroid").apply { mkdirs() }
    c.osmdroidTileCache = File(ctx.cacheDir, "osmdroid-tiles").apply { mkdirs() }
}

private fun delayColor(d: Int?): Int = when {
    d == null -> 0xFF5C6BC0.toInt()
    d <= 5 -> 0xFF2E9E5B.toInt()
    d <= 30 -> 0xFFE0A100.toInt()
    else -> 0xFFD32F2F.toInt()
}

private val FAV_GOLD = 0xFFFFB300.toInt()

/** MapView that says when a finger first touches it and when the last finger lifts. */
private class GestureMapView(ctx: Context) : MapView(ctx) {
    var onTouchChange: ((Boolean) -> Unit)? = null

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        when (event.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_POINTER_DOWN -> onTouchChange?.invoke(true)
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> onTouchChange?.invoke(false)
        }
        return super.dispatchTouchEvent(event)
    }
}

/** Stop dot (passed = blue, upcoming = white ring) or a flag with the name for the destination. */
private fun stopIcon(ctx: Context, passed: Boolean, dest: Boolean, label: String?, selected: Boolean): BitmapDrawable {
    val key = "stop|$passed|$dest|$label|$selected"
    iconCache[key]?.let { return it }
    val d = ctx.resources.displayMetrics.density
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    if (dest) {
        p.textSize = 12 * d; p.typeface = Typeface.DEFAULT_BOLD
        val text = "🏁 " + (label ?: "")
        val tw = p.measureText(text)
        val w = (tw + 20 * d).toInt(); val h = (40 * d).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = ACanvas(bmp)
        p.color = 0xFFD84315.toInt()
        cv.drawRoundRect(RectF(0f, 0f, w.toFloat(), 26 * d), 10 * d, 10 * d, p)
        val path = android.graphics.Path().apply { moveTo(w / 2f - 7 * d, 25 * d); lineTo(w / 2f + 7 * d, 25 * d); lineTo(w / 2f, 38 * d); close() }
        cv.drawPath(path, p)
        p.color = android.graphics.Color.WHITE
        cv.drawText(text, 10 * d, 18 * d, p)
        return BitmapDrawable(ctx.resources, bmp).also { iconCache[key] = it }
    }
    val sz = ((if (selected) 20 else 14) * d).toInt()
    val bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
    val cv = ACanvas(bmp)
    val r = sz / 2f
    p.color = if (passed) 0xFF2962FF.toInt() else 0xFFFF6D00.toInt()
    cv.drawCircle(r, r, r, p)
    p.color = if (passed) 0xFFBBDEFB.toInt() else android.graphics.Color.WHITE
    cv.drawCircle(r, r, r * 0.55f, p)
    return BitmapDrawable(ctx.resources, bmp).also { iconCache[key] = it }
}
private val iconCache = HashMap<String, BitmapDrawable>()

/**
 * Marker: a pill coloured by train type (Vande Bharat white, Superfast red, Express blue, Passenger green) with a small
 * train, the number and the type under it, and a dot for the delay. `body` overrides the colour (same-route view).
 * Cached per look.
 */
private fun trainIcon(ctx: Context, no: String, kind: TrainKind, dot: Int, body: Int?, selected: Boolean, fav: Boolean, compact: Boolean, approx: Boolean = false): BitmapDrawable {
    val key = "$no|$kind|$dot|$body|$selected|$fav|$compact|$approx"
    iconCache[key]?.let { return it }
    if (iconCache.size > 800) iconCache.clear()
    val d = ctx.resources.displayMetrics.density
    val light = body == null && kind == TrainKind.VandeBharat
    val bg = body ?: when (kind) {
        TrainKind.VandeBharat -> 0xFFFFFFFF.toInt()
        TrainKind.Superfast -> 0xFFD93A3A.toInt()
        TrainKind.Express -> 0xFF1F3C88.toInt()
        TrainKind.Passenger -> 0xFF1E8E4E.toInt()
    }
    val fg = if (light) 0xFF1E4FD8.toInt() else android.graphics.Color.WHITE
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.typeface = Typeface.DEFAULT_BOLD
    p.textSize = (if (compact) 11f else 12.5f) * d
    val numW = p.measureText(no)
    val emoji = if (compact) 0f else 15f * d
    val pad = 5 * d // room for the delay dot and the shadow
    val bodyH = (if (compact) 22f else 34f) * d
    val bodyW = (if (compact) 7 * d else 7 * d + emoji + 4 * d) + numW + 9 * d
    val bmp = Bitmap.createBitmap((bodyW + pad * 2).toInt(), (bodyH + pad * 2).toInt(), Bitmap.Config.ARGB_8888)
    val cv = ACanvas(bmp)
    val r = bodyH / 2
    val rect = RectF(pad, pad, pad + bodyW, pad + bodyH)
    p.color = 0x44000000
    cv.drawRoundRect(RectF(rect.left + 1 * d, rect.top + 2.5f * d, rect.right + 1 * d, rect.bottom + 2.5f * d), r, r, p)
    p.color = bg
    cv.drawRoundRect(rect, r, r, p)
    p.style = Paint.Style.STROKE
    if (light) { p.strokeWidth = 1.5f * d; p.color = 0xFF1E4FD8.toInt(); cv.drawRoundRect(rect, r, r, p) }
    if (fav) { p.strokeWidth = 2.5f * d; p.color = FAV_GOLD; cv.drawRoundRect(rect, r, r, p) }
    if (selected) {
        p.strokeWidth = 3f * d; p.color = if (light) 0xFF10172A.toInt() else android.graphics.Color.WHITE
        cv.drawRoundRect(RectF(rect.left + 1.5f * d, rect.top + 1.5f * d, rect.right - 1.5f * d, rect.bottom - 1.5f * d), r, r, p)
    }
    p.style = Paint.Style.FILL
    p.textAlign = Paint.Align.LEFT
    var x = rect.left + 7 * d
    if (!compact) {
        // Colour emoji ignore the paint colour but not its alpha.
        p.color = android.graphics.Color.BLACK
        p.textSize = emoji
        cv.drawText(kind.emoji, x, rect.centerY() + emoji * 0.36f, p)
        x += emoji + 4 * d
    }
    p.color = fg
    p.typeface = Typeface.DEFAULT_BOLD
    p.textSize = (if (compact) 11f else 12.5f) * d
    if (compact) cv.drawText(no, x, rect.centerY() + 4 * d, p)
    else {
        cv.drawText(no, x, rect.top + bodyH * 0.48f, p)
        p.textSize = 8.5f * d
        p.alpha = 225
        cv.drawText(kind.short, x, rect.top + bodyH * 0.84f, p)
        p.alpha = 255
    }
    // Delay dot on the top-right corner: green on time, amber up to 30 min late, red more.
    val cx = rect.right - 4 * d
    val cy = rect.top + 2 * d
    p.color = android.graphics.Color.WHITE
    cv.drawCircle(cx, cy, 5.5f * d, p)
    p.color = dot
    cv.drawCircle(cx, cy, 4f * d, p)
    // Approximate (board-only) trains are drawn lighter until their exact position is known.
    return BitmapDrawable(ctx.resources, bmp).also { if (approx && !selected) it.alpha = 165; iconCache[key] = it }
}

/** A round bubble with the number of trains grouped there. */
private fun clusterIcon(ctx: Context, n: Int): BitmapDrawable {
    val key = "cluster|$n"
    iconCache[key]?.let { return it }
    val d = ctx.resources.displayMetrics.density
    val sz = ((if (n >= 20) 44 else 36) * d).toInt()
    val bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
    val cv = ACanvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val r = sz / 2f
    p.color = 0x552F5BEA
    cv.drawCircle(r, r, r, p)
    p.color = 0xFF2F5BEA.toInt()
    cv.drawCircle(r, r, r * 0.78f, p)
    p.color = android.graphics.Color.WHITE
    p.typeface = Typeface.DEFAULT_BOLD
    p.textSize = 13 * d
    p.textAlign = Paint.Align.CENTER
    cv.drawText("$n", r, r + 4.5f * d, p)
    return BitmapDrawable(ctx.resources, bmp).also { iconCache[key] = it }
}

/** Dark top bar and overlays over the light map, as on a navigation app. */
@Composable
fun MapScreen(nav: MainViewModel, chart: AppViewModel, route: Route.Map) {
    MaterialTheme(colorScheme = LivechartDark, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        MapScreenBody(nav, chart, route)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MapScreenBody(nav: MainViewModel, chart: AppViewModel, route: Route.Map) {
    val ctx = LocalContext.current
    remember { initOsm(ctx); StationDb.init(ctx) }
    val vm: MapViewModel = viewModel()
    var satellite by rememberSaveable { mutableStateOf(false) }
    var rails by rememberSaveable { mutableStateOf(true) }
    var pickStation by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<String?>(route.focusTrain) }
    var myLoc by remember { mutableStateOf<MyLocationNewOverlay?>(null) }
    var centred by remember { mutableStateOf(false) }
    var selectedStop by remember { mutableStateOf<String?>(null) }
    // Panels stay small so the map is visible: each opens on a tap and closes after a choice or when the map is touched.
    var optionsOpen by rememberSaveable { mutableStateOf(false) }
    var routeOpen by rememberSaveable { mutableStateOf(false) }
    var legendOpen by rememberSaveable { mutableStateOf(false) }
    var cardFull by rememberSaveable { mutableStateOf(false) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    // Follow: the map stays on the chosen train and turns so it runs up the screen, like a driver's view.
    var follow by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val notRunning = t("{0} is not running now. Opening its live status.")
    LaunchedEffect(selected) { selectedStop = null; cardFull = false; if (selected == null) follow = false; selected?.let { vm.loadRoute(it) } }
    val locate = rememberLocationEnabler()
    val recentStations = nav.searches.filter { it.kind == "station" }.map { NtesStation(it.a, it.title) }
    val myTrains = remember(nav.searches, nav.alarms, nav.journeys) {
        (listOfNotNull(route.focusTrain) + nav.alarms.filter { it.active }.map { it.trainNo } + nav.searches.filter { it.kind == "train" }.map { it.a } + nav.journeys.map { it.trainNo }).distinct()
    }
    LaunchedEffect(nav.favourites, myTrains) { vm.setLists(nav.favourites, myTrains) }
    LaunchedEffect(Unit) { vm.start() }
    DisposableEffect(Unit) { onDispose { vm.stop() } }

    val mapView = remember {
        GestureMapView(ctx).apply {
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            minZoomLevel = 4.0
            maxZoomLevel = 19.0
            isTilesScaledToDpi = true
            val last = if (hasLocationPermission(ctx)) safely {
                val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager
                @Suppress("MissingPermission")
                (lm.getLastKnownLocation(android.location.LocationManager.NETWORK_PROVIDER) ?: lm.getLastKnownLocation(android.location.LocationManager.GPS_PROVIDER))
                    ?.let { it.latitude to it.longitude }
            }.getOrNull() else null
            val start = route.station?.let { StationDb.latLon(it) } ?: last
            controller.setZoom(if (route.station != null) 9.0 else 8.0)
            controller.setCenter(start?.let { GeoPoint(it.first, it.second) } ?: GeoPoint(25.4, 81.8))
        }
    }
    // Small train badges when zoomed out. Changes only when the zoom crosses the line, not on every frame.
    var compact by remember { mutableStateOf(mapView.zoomLevelDouble < 7.5) }
    // Whole zoom steps, for grouping crowded trains; changes only when a step is crossed.
    var zoomStep by remember { mutableIntStateOf(mapView.zoomLevelDouble.toInt()) }
    // Report the visible area whenever the map moves or zooms, and when fingers touch or leave it.
    DisposableEffect(mapView) {
        fun report(first: Boolean = false) {
            val bb = mapView.boundingBox
            val z = mapView.zoomLevelDouble
            if ((z < 7.5) != compact) compact = z < 7.5
            if (z.toInt() != zoomStep) zoomStep = z.toInt()
            vm.onViewport(Viewport(bb.latSouth, bb.latNorth, bb.lonWest, bb.lonEast, z), first)
        }
        val l = object : org.osmdroid.events.MapListener {
            override fun onScroll(event: org.osmdroid.events.ScrollEvent?): Boolean { report(); return false }
            override fun onZoom(event: org.osmdroid.events.ZoomEvent?): Boolean { report(); return false }
        }
        mapView.addMapListener(l)
        mapView.onTouchChange = { down ->
            vm.onTouch(down)
            if (down) { optionsOpen = false; routeOpen = false; legendOpen = false; cardFull = false; follow = false }
        }
        mapView.post { report(first = true) }
        onDispose { mapView.removeMapListener(l); mapView.onTouchChange = null }
    }
    val railOverlay = remember {
        TilesOverlay(org.osmdroid.tileprovider.MapTileProviderBasic(ctx, RAILWAYS), ctx).apply { loadingBackgroundColor = android.graphics.Color.TRANSPARENT }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> { mapView.onResume(); vm.start() }
                Lifecycle.Event.ON_PAUSE -> { mapView.onPause(); vm.stop() }
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs); mapView.onDetach() }
    }

    LaunchedEffect(follow, selected, vm.trains) {
        val tr = vm.trains.firstOrNull { it.trainNo == selected }
        if (!follow || tr == null) { if (!follow && mapView.mapOrientation != 0f) mapView.mapOrientation = 0f; return@LaunchedEffect }
        val prev = tr.stops.lastOrNull { it.passed }
        val next = tr.stops.firstOrNull { !it.passed }
        if (prev != null && next != null) {
            val dLon = Math.toRadians(next.lon - prev.lon)
            val la1 = Math.toRadians(prev.lat); val la2 = Math.toRadians(next.lat)
            val bearing = Math.toDegrees(Math.atan2(Math.sin(dLon) * Math.cos(la2), Math.cos(la1) * Math.sin(la2) - Math.sin(la1) * Math.cos(la2) * Math.cos(dLon)))
            mapView.mapOrientation = (-bearing).toFloat()
        }
        mapView.controller.animateTo(GeoPoint(tr.lat, tr.lon), maxOf(mapView.zoomLevelDouble, 12.0), 600L)
    }
    // Redraw the map only when what is drawn changes (new positions every 20 s, a selection, a layer switch),
    // never on every frame of a pan or zoom.
    val trainMarkers = remember { HashMap<String, Marker>() }
    LaunchedEffect(vm.trains, selected, vm.routes, nav.favourites, satellite, rails, selectedStop, myLoc, compact, vm.sameRoute, zoomStep) {
        val mv = mapView
        val wanted = if (satellite) SATELLITE_TILES else TileSourceFactory.MAPNIK
        if (mv.tileProvider.tileSource.name() != wanted.name()) mv.setTileSource(wanted)
        mv.overlays.clear()
        if (rails) mv.overlays.add(railOverlay)
        myLoc?.let { mv.overlays.add(it) }
        val sel = vm.trains.firstOrNull { it.trainNo == selected }
        if (sel != null) {
            // Route through every station (halts + passing) when loaded, else through halts only.
            val pts = vm.routes[sel.trainNo]?.takeIf { it.size > 1 }?.map { Triple(it.wtt, it.lat, it.lon) }
                ?: sel.stops.map { Triple(it.wtt, it.lat, it.lon) }
            val here = GeoPoint(sel.lat, sel.lon)
            val done = pts.filter { it.first <= sel.lastWtt }.map { GeoPoint(it.second, it.third) } + here
            val ahead = listOf(here) + pts.filter { it.first > sel.lastWtt }.map { GeoPoint(it.second, it.third) }
            if (done.size > 1) mv.overlays.add(Polyline(mv).apply {
                setPoints(done); outlinePaint.color = 0xFF2962FF.toInt(); outlinePaint.strokeWidth = 11f; outlinePaint.strokeCap = Paint.Cap.ROUND
            })
            if (ahead.size > 1) {
                mv.overlays.add(Polyline(mv).apply { setPoints(ahead); outlinePaint.color = 0x55000000; outlinePaint.strokeWidth = 14f; outlinePaint.strokeCap = Paint.Cap.ROUND })
                mv.overlays.add(Polyline(mv).apply {
                    setPoints(ahead); outlinePaint.color = 0xFFFF6D00.toInt(); outlinePaint.strokeWidth = 9f; outlinePaint.strokeCap = Paint.Cap.ROUND
                    outlinePaint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(28f, 14f), 0f)
                })
            }
            sel.stops.forEach { st ->
                mv.overlays.add(Marker(mv).apply {
                    position = GeoPoint(st.lat, st.lon)
                    icon = stopIcon(ctx, st.passed, st.isDest, if (st.isDest) st.name else null, st.code == selectedStop)
                    setAnchor(Marker.ANCHOR_CENTER, if (st.isDest) Marker.ANCHOR_BOTTOM else Marker.ANCHOR_CENTER)
                    setOnMarkerClickListener { _, _ -> selectedStop = st.code; true }
                    infoWindow = null
                })
            }
        }
        // Only trains in (or just around) the visible area are drawn, which keeps older phones smooth.
        val bb = mv.boundingBox
        val padLat = (bb.latNorth - bb.latSouth) * 0.3
        val padLon = (bb.lonEast - bb.lonWest) * 0.3
        val visible = vm.trains.filter {
            it.trainNo == selected || (it.lat in (bb.latSouth - padLat)..(bb.latNorth + padLat) && it.lon in (bb.lonWest - padLon)..(bb.lonEast + padLon))
        }
        // Zoomed out, trains close together become one bubble with a count (the selected train, favourites and the
        // same-route view are never grouped). Tapping a bubble zooms in on it.
        val grouped = HashSet<String>()
        if (zoomStep < 8 && vm.sameRoute == null) {
            val cell = 360.0 / Math.pow(2.0, zoomStep.toDouble()) / 5
            visible.filter { it.trainNo != selected && it.trainNo !in nav.favourites }
                .groupBy { Math.floor(it.lat / cell).toInt() to Math.floor(it.lon / cell).toInt() }
                .values.filter { it.size >= 3 }
                .forEach { g ->
                    grouped += g.map { it.trainNo }
                    val lat = g.map { it.lat }.average(); val lon = g.map { it.lon }.average()
                    mv.overlays.add(Marker(mv).apply {
                        position = GeoPoint(lat, lon)
                        icon = clusterIcon(ctx, g.size)
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        infoWindow = null
                        setOnMarkerClickListener { _, _ -> mv.controller.animateTo(GeoPoint(lat, lon), (zoomStep + 2).toDouble(), 400L); true }
                    })
                }
        }
        // Favourites and the selected train are drawn last so they sit on top.
        val shown = HashSet<String>()
        visible.filter { it.trainNo !in grouped }.sortedBy { (if (it.trainNo == selected) 2 else 0) + (if (it.trainNo in nav.favourites) 1 else 0) }.forEach { tr ->
            shown += tr.trainNo
            // Markers are kept and moved, not rebuilt, so a refresh does not stutter.
            val m = trainMarkers.getOrPut(tr.trainNo) { Marker(mv).apply { setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER); infoWindow = null } }
            m.position = GeoPoint(tr.lat, tr.lon)
            // On the same-route view, the colour shows the direction instead of the type: blue onward, orange backward.
            val sr = vm.sameRoute
            val routeColor = when {
                sr == null -> null
                tr.trainNo in sr.backward -> 0xFFFF6D00.toInt()
                else -> 0xFF2962FF.toInt()
            }
            m.icon = trainIcon(ctx, tr.trainNo, tr.kind, delayColor(tr.delayMin), routeColor, tr.trainNo == selected, tr.trainNo in nav.favourites, compact, tr.approx)
            // A train placed from a station board only: its exact position is read when it is tapped.
            m.setOnMarkerClickListener { _, _ -> selected = tr.trainNo; if (tr.approx) scope.launch { vm.track(tr.trainNo) }; true }
            mv.overlays.add(m)
        }
        trainMarkers.keys.retainAll(shown)
        if (!centred && route.focusTrain != null) vm.trains.firstOrNull { it.trainNo == route.focusTrain }?.let { f ->
            centred = true
            mv.post { mv.controller.setZoom(11.0); mv.controller.setCenter(GeoPoint(f.lat, f.lon)) }
        }
        mv.invalidate()
    }

    Scaffold(topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Brand.mapNavy, titleContentColor = Color.White, navigationIconContentColor = Color.White, actionIconContentColor = Color.White,
            ),
            navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) } },
            title = {
                Column {
                    Text(t("Live train map"), fontWeight = FontWeight.Bold)
                    Text("${vm.trains.size} ${t("trains on map")}", style = MaterialTheme.typography.labelMedium, color = Color(0xFF8FB4FF))
                }
            },
            actions = {
                IconButton(onClick = { searchOpen = true }) { Icon(Icons.Default.Search, t("Search train or station")) }
                IconButton(onClick = { vm.refreshNow() }, enabled = !vm.loading) { Icon(Icons.Default.Refresh, t("Refresh")) }
            },
        )
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())

            // Top-left: one small pill with the current choices; the full options open on a tap and close after a choice.
            Column(Modifier.align(Alignment.TopStart).padding(10.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val filterLabel = when (vm.filter) { "fav" -> t("Favourites"); "mine" -> t("Mine"); else -> t("All trains") }
                val layerLabel = (if (satellite) t("Satellite") else t("Normal")) + if (rails) " + " + t("Rail lines") else ""
                Surface(onClick = { optionsOpen = !optionsOpen; routeOpen = false }, shape = RoundedCornerShape(50), shadowElevation = 4.dp, color = Brand.mapNavy.copy(alpha = 0.92f)) {
                    Row(Modifier.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Tune, null, Modifier.size(16.dp), tint = Color(0xFF8FB4FF))
                        Spacer(Modifier.width(6.dp))
                        Text("$filterLabel · $layerLabel", style = MaterialTheme.typography.labelMedium, color = Color.White, maxLines = 1)
                        Icon(if (optionsOpen) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, Modifier.size(18.dp), tint = Color.White)
                    }
                }
                if (optionsOpen) Surface(shape = RoundedCornerShape(14.dp), shadowElevation = 6.dp, color = Brand.mapNavy.copy(alpha = 0.96f)) {
                    Column(Modifier.padding(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(t("Show"), Modifier.padding(start = 8.dp, top = 4.dp), style = MaterialTheme.typography.labelSmall, color = Color(0xFF8FB4FF))
                        Row {
                            MapToggle(t("All trains"), Icons.Default.Train, vm.filter == "all") { vm.applyFilter("all"); optionsOpen = false }
                            MapToggle(t("Favourites"), Icons.Default.Star, vm.filter == "fav") { vm.applyFilter("fav"); optionsOpen = false }
                            MapToggle(t("Mine"), Icons.Default.Person, vm.filter == "mine") { vm.applyFilter("mine"); optionsOpen = false }
                        }
                        Text(t("Map"), Modifier.padding(start = 8.dp, top = 4.dp), style = MaterialTheme.typography.labelSmall, color = Color(0xFF8FB4FF))
                        Row {
                            MapToggle(t("Normal"), Icons.Default.Map, !satellite) { satellite = false; optionsOpen = false }
                            MapToggle(t("Satellite"), Icons.Default.Satellite, satellite) { satellite = true; optionsOpen = false }
                            MapToggle(t("Rail lines"), Icons.Default.Timeline, rails) { rails = !rails; optionsOpen = false }
                        }
                    }
                }
                vm.sameRoute?.let { sr ->
                    SameRouteChip(sr, vm.routeDir, routeOpen, onToggle = { routeOpen = !routeOpen; optionsOpen = false },
                        onDir = { vm.setRouteDirection(it); routeOpen = false }, onClose = { vm.clearSameRoute(); routeOpen = false })
                }
            }
            // Right controls
            Column(Modifier.align(Alignment.CenterEnd).padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SmallFloatingActionButton(onClick = { mapView.controller.zoomIn() }, containerColor = MapFab, contentColor = Color.White, shape = RoundedCornerShape(12.dp)) { Icon(Icons.Default.Add, t("Zoom in")) }
                SmallFloatingActionButton(onClick = { mapView.controller.zoomOut() }, containerColor = MapFab, contentColor = Color.White, shape = RoundedCornerShape(12.dp)) { Icon(Icons.Default.Remove, t("Zoom out")) }
                SmallFloatingActionButton(onClick = {
                    locate.request { ok ->
                        if (ok) {
                            val ov = myLoc ?: MyLocationNewOverlay(GpsMyLocationProvider(ctx), mapView).also { myLoc = it }
                            ov.enableMyLocation()
                            ov.runOnFirstFix { mapView.post { ov.myLocation?.let { mapView.controller.animateTo(it, 11.0, 600L) } } }
                            mapView.invalidate()
                        }
                    }
                }, containerColor = MapFab, contentColor = Color.White, shape = RoundedCornerShape(12.dp)) { Icon(Icons.Default.MyLocation, t("My location")) }
                SmallFloatingActionButton(onClick = {
                    val favs = vm.trains.filter { it.trainNo in nav.favourites }.ifEmpty { vm.trains }
                    if (favs.isNotEmpty()) safely { mapView.zoomToBoundingBox(BoundingBox.fromGeoPoints(favs.map { GeoPoint(it.lat, it.lon) }).increaseByScale(1.4f), true, 60) }
                }, containerColor = MapFab, contentColor = Color.White, shape = RoundedCornerShape(12.dp)) { Icon(Icons.Default.ZoomOutMap, t("Show all trains")) }
                if (selected != null) SmallFloatingActionButton(onClick = { follow = !follow }, containerColor = if (follow) Color(0xFF3346B8) else MapFab, contentColor = Color.White,
                    shape = RoundedCornerShape(12.dp)) { Icon(Icons.Default.Navigation, t("Follow train")) }
                SmallFloatingActionButton(onClick = { legendOpen = !legendOpen }, containerColor = if (legendOpen) Color(0xFF3346B8) else MapFab, contentColor = Color.White,
                    shape = RoundedCornerShape(12.dp)) { Icon(Icons.Default.Info, t("Map key")) }
            }

            // Search: a train by number or name (found and followed even if it is not in view), or a station.
            if (searchOpen) MapSearchPanel(
                trainsOnMap = vm.trains, catalog = chart.trainList, searching = vm.searching,
                modifier = Modifier.align(Alignment.TopCenter).padding(8.dp),
                onTrain = { no ->
                    searchOpen = false
                    scope.launch {
                        val tr = vm.track(no)
                        if (tr != null) {
                            selected = no
                            mapView.controller.animateTo(GeoPoint(tr.lat, tr.lon), 10.0, 700L)
                        } else {
                            android.widget.Toast.makeText(ctx, notRunning.withArgs(no), android.widget.Toast.LENGTH_LONG).show()
                            nav.open(Route.Live(no))
                        }
                    }
                },
                onStation = { code, name ->
                    searchOpen = false; selected = null
                    nav.addSearch(RecentSearch("station", name, "", code, ""))
                    StationDb.latLon(code)?.let { mapView.controller.animateTo(GeoPoint(it.first, it.second), 13.0, 700L) }
                },
                onClose = { searchOpen = false },
            )
            LaunchedEffect(Unit) { chart.ensureTrainList() }

            // Bottom: progress, selected train, legend
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (vm.loading) Surface(shape = RoundedCornerShape(12.dp), shadowElevation = 4.dp) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text(vm.progress.ifEmpty { t("Loading…") }, style = MaterialTheme.typography.bodySmall)
                    }
                }
                vm.error?.takeIf { !vm.loading }?.let { e -> Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer) { Text(t(e), Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall) } }
                val sel = vm.trains.firstOrNull { it.trainNo == selected }
                val stop = sel?.stops?.firstOrNull { it.code == selectedStop }
                if (stop != null) Surface(shape = RoundedCornerShape(14.dp), shadowElevation = 6.dp, color = MaterialTheme.colorScheme.surface) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        CodeBadge(stop.code, 48)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stop.name + if (stop.isDest) " · " + t("Destination") else "", fontWeight = FontWeight.Bold)
                            Text(
                                (if (stop.passed) t("Passed") else "ETA " + (stop.eta ?: "--")) + (if (stop.platform.isNotEmpty() && stop.platform != "0") " · PF ${stop.platform}" else ""),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        IconButton(onClick = { selectedStop = null }) { Icon(Icons.Default.Close, t("Close")) }
                    }
                }
                if (sel != null) TrainCard(
                    sel, fav = sel.trainNo in nav.favourites, full = cardFull, onToggle = { cardFull = !cardFull },
                    onSameRoute = { vm.showSameRoute(sel.trainNo); cardFull = false },
                    onFav = { nav.toggleFavourite(sel.trainNo) },
                    onLive = { nav.open(Route.Live(sel.trainNo, sel.startDate)) },
                    onCenter = { mapView.controller.animateTo(GeoPoint(sel.lat, sel.lon), 12.0, 600L) },
                    onClose = { selected = null },
                )
                if (legendOpen) MapLegend(vm, vm.sameRoute != null, satellite, rails) { legendOpen = false }
                // Map data credits stay on screen (required by OpenStreetMap), as one small line.
                else Text(
                    (if (satellite) "Imagery © Esri" else "© OpenStreetMap") + if (rails) " · OpenRailwayMap" else "",
                    style = MaterialTheme.typography.labelSmall, color = Color(0xFF3A3F4B),
                    modifier = Modifier.background(Color.White.copy(alpha = 0.7f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
        }
    }

    if (pickStation) StationSearchDialog(recentStations, onPick = { s ->
        pickStation = false; selected = null
        nav.addSearch(RecentSearch("station", s.name, "", s.code, ""))
        StationDb.latLon(s.code)?.let { mapView.controller.animateTo(GeoPoint(it.first, it.second), 10.0, 600L) }
    }, onDismiss = { pickStation = false })
}

private val MapFab = Color(0xFF2B3A8C)

@Composable
private fun LegendDot(c: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).background(c, CircleShape))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color(0xFFD6DAEA))
    }
}

@Composable
private fun LegendSwatch(c: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 14.dp, height = 9.dp).background(c, RoundedCornerShape(5.dp)))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun MapToggle(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, on: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(10.dp), color = if (on) Color(0xFF3346B8) else Color.Transparent) {
        Row(Modifier.padding(horizontal = 9.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(16.dp), tint = if (on) Color.White else MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = if (on) Color.White else MaterialTheme.colorScheme.onSurface)
        }
    }
}

/**
 * The chosen train. Small by default (name, where it is, delay, Live status); tap it or the arrow for the route,
 * report age and more buttons. It shrinks again when the map is touched.
 */
@Composable
private fun TrainCard(tr: MapTrain, fav: Boolean, full: Boolean, onToggle: () -> Unit, onSameRoute: () -> Unit, onFav: () -> Unit, onLive: () -> Unit, onCenter: () -> Unit, onClose: () -> Unit) {
    // Swipe up: full live status. Swipe down: smaller card.
    val density = androidx.compose.ui.platform.LocalDensity.current
    val swipe = with(density) { 56.dp.toPx() }
    var dragged by remember { mutableFloatStateOf(0f) }
    Surface(
        onClick = onToggle, shape = RoundedCornerShape(18.dp), shadowElevation = 8.dp, color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.pointerInput(full) {
            detectVerticalDragGestures(
                onDragStart = { dragged = 0f },
                onDragEnd = { if (dragged < -swipe) onLive() else if (dragged > swipe && full) onToggle() },
                onVerticalDrag = { ch, dy -> ch.consume(); dragged += dy },
            )
        },
    ) {
        Column(Modifier.fillMaxWidth().animateContentSize().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 10.dp)) {
            Box(Modifier.fillMaxWidth().padding(end = 8.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(width = 36.dp, height = 4.dp).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(2.dp)))
            }
            Text(t("Swipe up for live status"), Modifier.fillMaxWidth().padding(end = 8.dp, top = 2.dp), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Row(verticalAlignment = Alignment.CenterVertically) {
                CodeBadge(tr.trainNo)
                Spacer(Modifier.width(8.dp))
                Text(tr.name, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                IconButton(onClick = onFav) {
                    Icon(if (fav) Icons.Default.Star else Icons.Default.StarBorder, t("Favourite"), tint = if (fav) Color(FAV_GOLD) else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, t("Close")) }
            }
            Column(Modifier.padding(end = 8.dp)) {
                if (tr.approx) Text(t("Approximate position from a station board. Reading the exact position…"), style = MaterialTheme.typography.labelSmall, color = PartTint)
                Text(tr.headline, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (tr.nextName != null) Text("${t("Next")}: ${tr.nextName}" + (tr.nextEta?.let { " · ETA $it" } ?: ""), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val d = tr.delayMin
                    Pill(if (d == null) "-" else if (d <= 0) t("On time") else "${t("Late by")} $d ${t("min")}", Color(delayColor(d)))
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = onCenter, modifier = Modifier.size(36.dp)) { Icon(Icons.Default.CenterFocusStrong, t("Center"), Modifier.size(20.dp)) }
                    Button(onClick = onLive, contentPadding = PaddingValues(horizontal = 14.dp), modifier = Modifier.height(36.dp)) { Text(t("Live status"), maxLines = 1) }
                    Icon(if (full) Icons.Default.ExpandMore else Icons.Default.ExpandLess, if (full) t("Less") else t("More"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (full) {
                    // The next few halts, so most questions are answered without leaving the map.
                    val next = tr.stops.filter { !it.passed }.take(4)
                    if (next.isNotEmpty()) Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(t("Next stops"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        next.forEach { st ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(8.dp).background(Color(0xFFFF6D00), CircleShape))
                                Spacer(Modifier.width(8.dp))
                                Text("${st.name} (${st.code})", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                Text((st.eta ?: "--") + if (st.platform.isNotEmpty() && st.platform != "0") " · PF ${st.platform}" else "",
                                    style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    if (tr.destName.isNotEmpty()) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Flag, null, Modifier.size(16.dp), tint = Color(0xFFFF6D00))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "${t("Route to destination")}: ${tr.destName}" + (tr.destEta?.let { " · ETA $it" } ?: "") +
                                (tr.kmLeft?.let { " · $it ${t("km left")}" } ?: "") + " · ${tr.stops.count { !it.passed }} ${t("stops left")}",
                            style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        tr.reportAgeMin?.let { Pill("${t("NTES report")} $it ${t("min old")}", if (it >= 10) PartTint else UnknownTint) }
                        if (tr.estimated) Pill(t("position estimated"), Indigo)
                    }
                    if (!tr.atStation && (tr.reportAgeMin ?: 0) >= 15) {
                        Text(t("No new report for a while. The train may be stopped between stations, for example to let a faster train pass."), style = MaterialTheme.typography.labelSmall, color = PartTint, modifier = Modifier.padding(top = 6.dp))
                    }
                    Text(t("Tap a stop on the map for its time"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                    FilledTonalButton(onClick = onSameRoute, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        Icon(Icons.Default.AltRoute, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text(t("Trains on the same route (onward and backward)"), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** Map key: each train group with its colour and count, tick to show or hide it; delay colours and data notes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MapLegend(vm: MapViewModel, sameRoute: Boolean, satellite: Boolean, rails: Boolean, onClose: () -> Unit) {
    Surface(shape = RoundedCornerShape(14.dp), color = Brand.mapNavy.copy(alpha = 0.96f)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t("Map key"), fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.weight(1f))
                val allShown = vm.hidden.isEmpty()
                TextButton(onClick = { vm.showAllCategories(!allShown) }) { Text(if (allShown) t("Hide all") else t("Show all"), color = Color(0xFF8FB4FF)) }
                IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) { Icon(Icons.Default.Close, t("Close"), tint = Color.White, modifier = Modifier.size(18.dp)) }
            }
            MapCategory.entries.forEach { c ->
                val on = c !in vm.hidden
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { vm.toggleCategory(c) }.padding(vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(if (on) Icons.Default.Check else Icons.Default.Remove, null, Modifier.size(16.dp), tint = if (on) Color.White else Color(0xFF6B7385))
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.size(12.dp).background(Color(markerColor(c.kind)), CircleShape))
                    Spacer(Modifier.width(8.dp))
                    Text(t(c.label), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = if (on) Color.White else Color(0xFF6B7385))
                    Text("${vm.counts[c] ?: 0}", style = MaterialTheme.typography.labelMedium, color = Color(0xFFAAB0C6))
                }
            }
            if (sameRoute) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                Text(t("Direction:"), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color.White)
                LegendSwatch(Color(0xFF2962FF), t("Onward"))
                LegendSwatch(Color(0xFFFF6D00), t("Backward"))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(top = 4.dp)) {
                Text(t("Status:"), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color.White)
                LegendDot(Color(0xFF2E9E5B), t("On time"))
                LegendDot(Color(0xFFE0A100), "≤30 ${t("min late")}")
                LegendDot(Color(0xFFD32F2F), ">30 ${t("min late")}")
                LegendDot(Color(FAV_GOLD), t("Favourite") + " (" + t("gold ring") + ")")
            }
            Text(
                t("Positions are estimated from NTES reports and move every 20 s; data refreshes every 2 min.") + " " +
                    (if (satellite) "Imagery © Esri" else "© OpenStreetMap") + if (rails) ", OpenRailwayMap" else "",
                style = MaterialTheme.typography.labelSmall, color = Color(0xFFAAB0C6),
            )
        }
    }
}

private fun markerColor(k: TrainKind): Int = when (k) {
    TrainKind.VandeBharat -> 0xFFFFFFFF.toInt()
    TrainKind.Superfast -> 0xFFD93A3A.toInt()
    TrainKind.Express -> 0xFF1F3C88.toInt()
    TrainKind.Passenger -> 0xFF1E8E4E.toInt()
}

/** Search on the map: trains already on the map first, then every train by number or name, then stations. */
@Composable
private fun MapSearchPanel(
    trainsOnMap: List<MapTrain>, catalog: List<com.livechart.app.data.TrainListItem>, searching: String?, modifier: Modifier,
    onTrain: (String) -> Unit, onStation: (String, String) -> Unit, onClose: () -> Unit,
) {
    var q by rememberSaveable { mutableStateOf("") }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { safely { focus.requestFocus() } }
    val query = q.trim()
    val onMap = remember(query, trainsOnMap) {
        if (query.length < 2) emptyList() else trainsOnMap.filter { it.trainNo.startsWith(query) || it.name.contains(query, true) }.take(5)
    }
    val others = remember(query, catalog, onMap) {
        if (query.length < 2) emptyList() else {
            val seen = onMap.map { it.trainNo }.toSet()
            catalog.asSequence().filter { (it.number.startsWith(query) || it.name.contains(query, true)) && it.number !in seen }.take(8).toList()
        }
    }
    val stations = remember(query) { if (query.length < 2 || query.all { it.isDigit() }) emptyList() else StationDb.search(query, 5) }
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), shadowElevation = 10.dp, color = Brand.mapNavy) {
        Column(Modifier.padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Search, null, tint = Color(0xFF8FB4FF), modifier = Modifier.padding(horizontal = 6.dp))
                androidx.compose.foundation.text.BasicTextField(
                    q, { q = it }, singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = androidx.compose.ui.unit.TextUnit(16f, androidx.compose.ui.unit.TextUnitType.Sp)),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = {
                        val d = query.filter { it.isDigit() }
                        if (d.length == 5) onTrain(d) else onMap.firstOrNull()?.let { onTrain(it.trainNo) } ?: others.firstOrNull()?.let { onTrain(it.number) }
                    }),
                    modifier = Modifier.weight(1f).focusRequester(focus).padding(vertical = 10.dp),
                    decorationBox = { inner -> Box { if (q.isEmpty()) Text(t("Train number, train name or station"), color = Color(0xFF8A93AD)); inner() } },
                )
                if (searching != null) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, t("Close"), tint = Color.White) }
            }
            val rowMod = Modifier.fillMaxWidth().padding(vertical = 2.dp)
            onMap.forEach { tr ->
                SearchRow("🟢", "${tr.trainNo} · ${tr.name}", t("On the map") + " · " + tr.headline, rowMod) { onTrain(tr.trainNo) }
            }
            others.forEach { tr -> SearchRow("🚆", "${tr.number} · ${tr.name.toTitleCase()}", t("Find on map"), rowMod) { onTrain(tr.number) } }
            stations.forEach { st -> SearchRow("📍", "${st.code} · ${st.name.toTitleCase()}", t("Station"), rowMod) { onStation(st.code, st.name) } }
            if (query.length >= 2 && onMap.isEmpty() && others.isEmpty() && stations.isEmpty())
                Text(t("Nothing found. Type a 5-digit train number and press search."), Modifier.padding(10.dp), color = Color(0xFFAAB0C6), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SearchRow(emoji: String, title: String, sub: String, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(emoji)
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(sub, color = Color(0xFFAAB0C6), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}

/** Same-route view as one small chip ("Same route as 26505 · Both 18"); the direction choice opens on a tap. */
@Composable
private fun SameRouteChip(sr: MapViewModel.SameRoute, dir: String, open: Boolean, onToggle: () -> Unit, onDir: (String) -> Unit, onClose: () -> Unit) {
    val options = listOf(
        Triple("both", t("Both"), sr.onward.size + sr.backward.size),
        Triple("onward", "↑ " + t("Onward"), sr.onward.size),
        Triple("backward", "↓ " + t("Backward"), sr.backward.size),
    )
    val current = options.firstOrNull { it.first == dir } ?: options.first()
    Surface(onClick = onToggle, shape = RoundedCornerShape(if (open) 14.dp else 50.dp), shadowElevation = 4.dp, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = if (open) 8.dp else 2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AltRoute, null, Modifier.size(16.dp), tint = Indigo)
                Spacer(Modifier.width(6.dp))
                Text(
                    t("Same route as {0}").withArgs(sr.trainNo) + " · " + if (sr.loading) t("Finding trains on this route…") else "${current.second} ${current.third}",
                    fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                )
                if (sr.loading) CircularProgressIndicator(Modifier.padding(horizontal = 6.dp).size(12.dp), strokeWidth = 2.dp)
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.Close, t("Close"), Modifier.size(16.dp)) }
            }
            if (open) {
                Text(sr.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    options.forEach { (k, label, n) ->
                        FilterChip(selected = dir == k, onClick = { onDir(k) }, label = { Text("$label $n", style = MaterialTheme.typography.labelMedium) })
                    }
                }
            }
        }
    }
}

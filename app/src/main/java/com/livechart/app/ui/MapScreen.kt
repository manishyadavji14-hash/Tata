package com.livechart.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as ACanvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.BorderStroke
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
private val SATELLITE = object : OnlineTileSourceBase(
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

/** Round badge with the train number, used as the map marker. Cached per look. */
private fun trainIcon(ctx: Context, no: String, color: Int, selected: Boolean, fav: Boolean, compact: Boolean): BitmapDrawable {
    val key = "$no|$color|$selected|$fav|$compact"
    iconCache[key]?.let { return it }
    if (iconCache.size > 800) iconCache.clear()
    val dens = ctx.resources.displayMetrics.density
    val w = ((if (compact) 58 else 80) * dens).toInt(); val h = ((if (compact) 26 else 34) * dens).toInt()
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val cv = ACanvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val r = h / 2f
    p.color = 0x55000000
    cv.drawRoundRect(RectF(2 * dens, 3 * dens, w.toFloat(), h.toFloat()), r, r, p)
    p.color = if (fav) FAV_GOLD else color
    cv.drawRoundRect(RectF(0f, 0f, w - 2 * dens, h - 3 * dens), r, r, p)
    if (fav) { p.color = color; cv.drawCircle(r - 1 * dens, (h - 3 * dens) / 2, r * 0.55f, p) }
    if (selected) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 3 * dens; p.color = android.graphics.Color.WHITE
        cv.drawRoundRect(RectF(1.5f * dens, 1.5f * dens, w - 3.5f * dens, h - 4.5f * dens), r, r, p); p.style = Paint.Style.FILL
    }
    p.color = if (fav) 0xFF3E2723.toInt() else android.graphics.Color.WHITE
    p.textSize = (if (compact) 11 else 13) * dens; p.typeface = Typeface.DEFAULT_BOLD; p.textAlign = Paint.Align.CENTER
    cv.drawText((if (fav) "★ " else "") + no, (w - 2 * dens) / 2 + (if (fav) 4 * dens else 0f), (h - 3 * dens) / 2 + 4.5f * dens, p)
    return BitmapDrawable(ctx.resources, bmp).also { iconCache[key] = it }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(nav: MainViewModel, chart: AppViewModel, route: Route.Map) {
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
    LaunchedEffect(selected) { selectedStop = null; selected?.let { vm.loadRoute(it) } }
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
            val last = if (hasLocationPermission(ctx)) runCatching {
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
    // Report the visible area whenever the map moves or zooms, and when fingers touch or leave it.
    DisposableEffect(mapView) {
        fun report(first: Boolean = false) {
            val bb = mapView.boundingBox
            val z = mapView.zoomLevelDouble
            if ((z < 7.5) != compact) compact = z < 7.5
            vm.onViewport(Viewport(bb.latSouth, bb.latNorth, bb.lonWest, bb.lonEast, z), first)
        }
        val l = object : org.osmdroid.events.MapListener {
            override fun onScroll(event: org.osmdroid.events.ScrollEvent?): Boolean { report(); return false }
            override fun onZoom(event: org.osmdroid.events.ZoomEvent?): Boolean { report(); return false }
        }
        mapView.addMapListener(l)
        mapView.onTouchChange = { down -> vm.onTouch(down) }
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

    // Redraw the map only when what is drawn changes (new positions every 20 s, a selection, a layer switch),
    // never on every frame of a pan or zoom.
    val trainMarkers = remember { HashMap<String, Marker>() }
    LaunchedEffect(vm.trains, selected, vm.routes, nav.favourites, satellite, rails, selectedStop, myLoc, compact, vm.sameRoute) {
        val mv = mapView
        val wanted = if (satellite) SATELLITE else TileSourceFactory.MAPNIK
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
        // Favourites and the selected train are drawn last so they sit on top.
        val shown = HashSet<String>()
        vm.trains.sortedBy { (if (it.trainNo == selected) 2 else 0) + (if (it.trainNo in nav.favourites) 1 else 0) }.forEach { tr ->
            shown += tr.trainNo
            // Markers are kept and moved, not rebuilt, so a refresh does not stutter.
            val m = trainMarkers.getOrPut(tr.trainNo) { Marker(mv).apply { setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER); infoWindow = null } }
            m.position = GeoPoint(tr.lat, tr.lon)
            // On the same-route view, colour shows the direction: blue onward, orange backward.
            val sr = vm.sameRoute
            val color = when {
                sr == null -> delayColor(tr.delayMin)
                tr.trainNo in sr.backward -> 0xFFFF6D00.toInt()
                else -> 0xFF2962FF.toInt()
            }
            m.icon = trainIcon(ctx, tr.trainNo, color, tr.trainNo == selected, tr.trainNo in nav.favourites, compact)
            m.setOnMarkerClickListener { _, _ -> selected = tr.trainNo; true }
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
            navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) } },
            title = {
                Column {
                    Text(t("Live train map"), fontWeight = FontWeight.Bold)
                    Text("${vm.trains.size} ${t("trains on map")}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            },
            actions = {
                IconButton(onClick = { pickStation = true }) { Icon(Icons.Default.Search, t("Go to station")) }
                IconButton(onClick = { vm.refreshNow() }, enabled = !vm.loading) { Icon(Icons.Default.Refresh, t("Refresh")) }
            },
        )
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())

            // Top-left controls
            Column(Modifier.align(Alignment.TopStart).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(shape = RoundedCornerShape(14.dp), shadowElevation = 4.dp, color = MaterialTheme.colorScheme.surface) {
                    Row(Modifier.padding(4.dp)) {
                        MapToggle(t("All trains"), Icons.Default.Train, vm.filter == "all") { vm.applyFilter("all") }
                        MapToggle(t("Favourites"), Icons.Default.Star, vm.filter == "fav") { vm.applyFilter("fav") }
                        MapToggle(t("Mine"), Icons.Default.Person, vm.filter == "mine") { vm.applyFilter("mine") }
                    }
                }
                vm.sameRoute?.let { sr -> SameRouteCard(sr, vm.routeDir, onDir = { vm.setRouteDirection(it) }, onClose = { vm.clearSameRoute() }) }
                Surface(shape = RoundedCornerShape(14.dp), shadowElevation = 4.dp, color = MaterialTheme.colorScheme.surface) {
                    Row(Modifier.padding(4.dp)) {
                        MapToggle(t("Normal"), Icons.Default.Map, !satellite) { satellite = false }
                        MapToggle(t("Satellite"), Icons.Default.Satellite, satellite) { satellite = true }
                        MapToggle(t("Rail lines"), Icons.Default.Timeline, rails) { rails = !rails }
                    }
                }
            }
            // Right controls
            Column(Modifier.align(Alignment.CenterEnd).padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SmallFloatingActionButton(onClick = { mapView.controller.zoomIn() }) { Icon(Icons.Default.Add, t("Zoom in")) }
                SmallFloatingActionButton(onClick = { mapView.controller.zoomOut() }) { Icon(Icons.Default.Remove, t("Zoom out")) }
                SmallFloatingActionButton(onClick = {
                    locate.request { ok ->
                        if (ok) {
                            val ov = myLoc ?: MyLocationNewOverlay(GpsMyLocationProvider(ctx), mapView).also { myLoc = it }
                            ov.enableMyLocation()
                            ov.runOnFirstFix { mapView.post { ov.myLocation?.let { mapView.controller.animateTo(it, 11.0, 600L) } } }
                            mapView.invalidate()
                        }
                    }
                }) { Icon(Icons.Default.MyLocation, t("My location")) }
                SmallFloatingActionButton(onClick = {
                    val favs = vm.trains.filter { it.trainNo in nav.favourites }.ifEmpty { vm.trains }
                    if (favs.isNotEmpty()) runCatching { mapView.zoomToBoundingBox(BoundingBox.fromGeoPoints(favs.map { GeoPoint(it.lat, it.lon) }).increaseByScale(1.4f), true, 60) }
                }) { Icon(Icons.Default.ZoomOutMap, t("Show all trains")) }
            }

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
                    sel, fav = sel.trainNo in nav.favourites,
                    onSameRoute = { vm.showSameRoute(sel.trainNo) },
                    onFav = { nav.toggleFavourite(sel.trainNo) },
                    onLive = { nav.open(Route.Live(sel.trainNo, sel.startDate)) },
                    onCenter = { mapView.controller.animateTo(GeoPoint(sel.lat, sel.lon), 12.0, 600L) },
                    onClose = { selected = null },
                )
                Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)) {
                    Column(Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (vm.sameRoute != null) {
                                LegendSwatch(Color(0xFF2962FF), t("Onward"))
                                LegendSwatch(Color(0xFFFF6D00), t("Backward"))
                            } else {
                                LegendSwatch(Color(0xFF2E9E5B), t("On time"))
                                LegendSwatch(Color(0xFFE0A100), "≤30 ${t("min late")}")
                                LegendSwatch(Color(0xFFD32F2F), ">30 ${t("min late")}")
                            }
                            LegendSwatch(Color(FAV_GOLD), "★ " + t("Favourite"))
                        }
                        Text(
                            t("Positions are estimated from NTES reports and move every 20 s; data refreshes every 2 min.") + " " +
                                (if (satellite) "Imagery © Esri" else "© OpenStreetMap") + if (rails) ", OpenRailwayMap" else "",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }

    if (pickStation) StationSearchDialog(recentStations, onPick = { s ->
        pickStation = false; selected = null
        nav.addSearch(RecentSearch("station", s.name, "", s.code, ""))
        StationDb.latLon(s.code)?.let { mapView.controller.animateTo(GeoPoint(it.first, it.second), 10.0, 600L) }
    }, onDismiss = { pickStation = false })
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
    Surface(onClick = onClick, shape = RoundedCornerShape(10.dp), color = if (on) Indigo else Color.Transparent) {
        Row(Modifier.padding(horizontal = 9.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(16.dp), tint = if (on) Color.White else MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = if (on) Color.White else MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun TrainCard(tr: MapTrain, fav: Boolean, onSameRoute: () -> Unit, onFav: () -> Unit, onLive: () -> Unit, onCenter: () -> Unit, onClose: () -> Unit) {
    Surface(shape = RoundedCornerShape(18.dp), shadowElevation = 8.dp, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CodeBadge(tr.trainNo)
                Spacer(Modifier.width(8.dp))
                Text(tr.name, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
                IconButton(onClick = onFav) {
                    Icon(if (fav) Icons.Default.Star else Icons.Default.StarBorder, t("Favourite"), tint = if (fav) Color(FAV_GOLD) else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, t("Close")) }
            }
            Text(tr.headline, fontWeight = FontWeight.SemiBold)
            if (tr.nextName != null) Text("${t("Next")}: ${tr.nextName}" + (tr.nextEta?.let { " · ETA $it" } ?: ""), style = MaterialTheme.typography.bodySmall)
            if (tr.destName.isNotEmpty()) Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Flag, null, Modifier.size(16.dp), tint = Color(0xFFFF6D00))
                Spacer(Modifier.width(4.dp))
                Text(
                    "${t("Route to destination")}: ${tr.destName}" + (tr.destEta?.let { " · ETA $it" } ?: "") +
                        (tr.kmLeft?.let { " · $it ${t("km left")}" } ?: "") + " · ${tr.stops.count { !it.passed }} ${t("stops left")}",
                    style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
                )
            }
            Text(t("Tap a stop on the map for its time"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val d = tr.delayMin
                Pill(if (d == null) "-" else if (d <= 0) t("On time") else "${t("Late by")} $d ${t("min")}", Color(delayColor(d)))
                tr.reportAgeMin?.let { Pill("${t("NTES report")} $it ${t("min old")}", if (it >= 10) PartTint else UnknownTint) }
                if (tr.estimated) Pill(t("position estimated"), Indigo)
            }
            if (!tr.atStation && (tr.reportAgeMin ?: 0) >= 15) {
                Text(t("No new report for a while. The train may be stopped between stations, for example to let a faster train pass."), style = MaterialTheme.typography.labelSmall, color = PartTint, modifier = Modifier.padding(top = 6.dp))
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onFav, modifier = Modifier.weight(1f)) {
                    Icon(if (fav) Icons.Default.Star else Icons.Default.StarBorder, null, Modifier.size(18.dp), tint = if (fav) Color(FAV_GOLD) else LocalContentColor.current)
                    Spacer(Modifier.width(4.dp)); Text(if (fav) t("Favourite") else t("Add to favourites"), maxLines = 1)
                }
                OutlinedButton(onClick = onCenter) { Icon(Icons.Default.CenterFocusStrong, t("Center"), Modifier.size(18.dp)) }
                Button(onClick = onLive, modifier = Modifier.weight(1f)) { Text(t("Live status"), maxLines = 1) }
            }
            Spacer(Modifier.height(8.dp))
            FilledTonalButton(onClick = onSameRoute, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.AltRoute, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text(t("Trains on the same route (onward and backward)"), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
    }
}

/** Which trains share the chosen train's route, with Both / Onward / Backward to switch between them. */
@Composable
private fun SameRouteCard(sr: MapViewModel.SameRoute, dir: String, onDir: (String) -> Unit, onClose: () -> Unit) {
    Surface(shape = RoundedCornerShape(14.dp), shadowElevation = 4.dp, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AltRoute, null, Modifier.size(18.dp), tint = Indigo)
                Spacer(Modifier.width(6.dp))
                Column(Modifier.weight(1f, fill = false)) {
                    Text(t("Same route as {0}").withArgs(sr.trainNo), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                    Text(if (sr.loading) t("Finding trains on this route…") else sr.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                if (sr.loading) CircularProgressIndicator(Modifier.padding(horizontal = 6.dp).size(14.dp), strokeWidth = 2.dp)
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, t("Close"), Modifier.size(18.dp)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    Triple("both", t("Both"), sr.onward.size + sr.backward.size),
                    Triple("onward", "↑ " + t("Onward"), sr.onward.size),
                    Triple("backward", "↓ " + t("Backward"), sr.backward.size),
                ).forEach { (k, label, n) ->
                    FilterChip(selected = dir == k, onClick = { onDir(k) }, label = { Text("$label $n", style = MaterialTheme.typography.labelMedium) })
                }
            }
        }
    }
}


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

/** Round badge with the train number, used as the map marker. */
private fun trainIcon(ctx: Context, no: String, color: Int, selected: Boolean): BitmapDrawable {
    val dens = ctx.resources.displayMetrics.density
    val w = (78 * dens).toInt(); val h = (36 * dens).toInt()
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val cv = ACanvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.color = 0x55000000
    cv.drawRoundRect(RectF(2 * dens, 4 * dens, w - 1 * dens, h - 1 * dens), 18 * dens, 18 * dens, p)
    p.color = color
    cv.drawRoundRect(RectF(0f, 0f, w - 3 * dens, h - 5 * dens), 16 * dens, 16 * dens, p)
    if (selected) { p.style = Paint.Style.STROKE; p.strokeWidth = 3 * dens; p.color = android.graphics.Color.WHITE; cv.drawRoundRect(RectF(1.5f * dens, 1.5f * dens, w - 4.5f * dens, h - 6.5f * dens), 15 * dens, 15 * dens, p); p.style = Paint.Style.FILL }
    p.color = android.graphics.Color.WHITE
    p.textSize = 14 * dens; p.typeface = Typeface.DEFAULT_BOLD; p.textAlign = Paint.Align.CENTER
    cv.drawText("🚆 $no", (w - 3 * dens) / 2, (h - 5 * dens) / 2 + 5 * dens, p)
    return BitmapDrawable(ctx.resources, bmp)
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
    var fitDone by remember { mutableStateOf(false) }
    val locate = rememberLocationEnabler()
    val recentStations = nav.searches.filter { it.kind == "station" }.map { NtesStation(it.a, it.title) }
    val myTrains = remember(nav.searches, nav.alarms, nav.journeys) {
        (listOfNotNull(route.focusTrain) + nav.alarms.filter { it.active }.map { it.trainNo } + nav.searches.filter { it.kind == "train" }.map { it.a } + nav.journeys.map { it.trainNo }).distinct()
    }

    LaunchedEffect(route) {
        if (route.station != null) vm.showStation(route.station, StationDb.name(route.station) ?: route.station)
        else vm.showMine(myTrains, route.focusTrain)
        vm.startAuto()
    }
    DisposableEffect(Unit) { onDispose { vm.stopAuto() } }

    val mapView = remember {
        MapView(ctx).apply {
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.SHOW_AND_FADEOUT)
            controller.setZoom(5.0)
            controller.setCenter(GeoPoint(23.5, 80.0))
            minZoomLevel = 4.0
            maxZoomLevel = 19.0
            isTilesScaledToDpi = true
        }
    }
    val railOverlay = remember {
        TilesOverlay(org.osmdroid.tileprovider.MapTileProviderBasic(ctx, RAILWAYS), ctx).apply { loadingBackgroundColor = android.graphics.Color.TRANSPARENT }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs); mapView.onDetach() }
    }

    Scaffold(topBar = {
        TopAppBar(
            navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back")) } },
            title = {
                Column {
                    Text(t("Live train map"), fontWeight = FontWeight.Bold)
                    Text(
                        if (vm.source == "station") "${t("Trains near")} ${vm.station?.second ?: ""}" else t("My trains"),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                    )
                }
            },
            actions = { IconButton(onClick = { vm.refresh() }, enabled = !vm.loading) { Icon(Icons.Default.Refresh, t("Refresh")) } },
        )
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize()) { mv ->
                mv.setTileSource(if (satellite) SATELLITE else TileSourceFactory.MAPNIK)
                mv.overlays.clear()
                if (rails) mv.overlays.add(railOverlay)
                myLoc?.let { mv.overlays.add(it) }
                val sel = vm.trains.firstOrNull { it.trainNo == selected }
                // Route of the selected train: travelled part in blue, rest grey.
                if (sel != null && sel.route.size > 1) {
                    val done = sel.route.take(sel.passedCount) + listOf(sel.lat to sel.lon)
                    val ahead = listOf(sel.lat to sel.lon) + sel.route.drop(sel.passedCount)
                    mv.overlays.add(Polyline(mv).apply { setPoints(done.map { GeoPoint(it.first, it.second) }); outlinePaint.color = 0xFF2962FF.toInt(); outlinePaint.strokeWidth = 10f })
                    mv.overlays.add(Polyline(mv).apply { setPoints(ahead.map { GeoPoint(it.first, it.second) }); outlinePaint.color = 0xAA9E9E9E.toInt(); outlinePaint.strokeWidth = 8f })
                }
                vm.station?.takeIf { vm.source == "station" }?.let { st ->
                    StationDb.latLon(st.first)?.let { ll ->
                        mv.overlays.add(Marker(mv).apply { position = GeoPoint(ll.first, ll.second); title = st.second; setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM) })
                    }
                }
                vm.trains.forEach { tr ->
                    mv.overlays.add(Marker(mv).apply {
                        position = GeoPoint(tr.lat, tr.lon)
                        icon = trainIcon(ctx, tr.trainNo, delayColor(tr.delayMin), tr.trainNo == selected)
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        setOnMarkerClickListener { _, _ -> selected = tr.trainNo; true }
                        infoWindow = null
                    })
                }
                if (!fitDone && vm.trains.isNotEmpty()) {
                    fitDone = true
                    val focus = vm.trains.firstOrNull { it.trainNo == route.focusTrain }
                    mv.post {
                        if (focus != null) { mv.controller.setZoom(11.0); mv.controller.setCenter(GeoPoint(focus.lat, focus.lon)) }
                        else if (vm.trains.size == 1) { mv.controller.setZoom(10.0); mv.controller.setCenter(GeoPoint(vm.trains[0].lat, vm.trains[0].lon)) }
                        else runCatching { mv.zoomToBoundingBox(BoundingBox.fromGeoPoints(vm.trains.map { GeoPoint(it.lat, it.lon) }).increaseByScale(1.3f), false, 60) }
                    }
                }
                mv.invalidate()
            }

            // Top controls
            Column(Modifier.align(Alignment.TopStart).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(shape = RoundedCornerShape(14.dp), shadowElevation = 4.dp, color = MaterialTheme.colorScheme.surface) {
                    Row(Modifier.padding(4.dp)) {
                        MapToggle(t("Normal"), Icons.Default.Map, !satellite) { satellite = false }
                        MapToggle(t("Satellite"), Icons.Default.Satellite, satellite) { satellite = true }
                    }
                }
                Surface(shape = RoundedCornerShape(14.dp), shadowElevation = 4.dp, color = MaterialTheme.colorScheme.surface) {
                    Row(Modifier.padding(4.dp)) {
                        MapToggle(t("My trains"), Icons.Default.Train, vm.source == "mine") { fitDone = false; vm.showMine(myTrains) }
                        MapToggle(t("Near station"), Icons.Default.LocationOn, vm.source == "station") { pickStation = true }
                    }
                }
                Surface(shape = RoundedCornerShape(14.dp), shadowElevation = 4.dp, color = MaterialTheme.colorScheme.surface) {
                    MapToggle(t("Railway lines"), Icons.Default.Timeline, rails) { rails = !rails }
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
                            ov.enableMyLocation(); ov.enableFollowLocation()
                            mapView.controller.setZoom(12.0)
                            mapView.invalidate()
                        }
                    }
                }) { Icon(Icons.Default.MyLocation, t("My location")) }
                SmallFloatingActionButton(onClick = {
                    if (vm.trains.isNotEmpty()) runCatching { mapView.zoomToBoundingBox(BoundingBox.fromGeoPoints(vm.trains.map { GeoPoint(it.lat, it.lon) }).increaseByScale(1.3f), true, 60) }
                }) { Icon(Icons.Default.ZoomOutMap, t("Show all trains")) }
            }

            // Status + selected train card
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (vm.loading) Surface(shape = RoundedCornerShape(12.dp), shadowElevation = 4.dp) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text(vm.progress.ifEmpty { t("Loading…") })
                    }
                }
                vm.error?.let { e -> Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.errorContainer) { Text(t(e), Modifier.padding(10.dp)) } }
                val sel = vm.trains.firstOrNull { it.trainNo == selected }
                if (sel != null) TrainCard(sel, onLive = { nav.open(Route.Live(sel.trainNo, sel.startDate)) }, onCenter = {
                    mapView.controller.animateTo(GeoPoint(sel.lat, sel.lon), 12.0, 600L)
                }, onClose = { selected = null })
                else if (vm.trains.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(vm.trains, key = { it.trainNo }) { tr ->
                            Surface(onClick = { selected = tr.trainNo; mapView.controller.animateTo(GeoPoint(tr.lat, tr.lon), 11.0, 600L) }, shape = RoundedCornerShape(12.dp), shadowElevation = 4.dp) {
                                Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(10.dp).background(Color(delayColor(tr.delayMin)), CircleShape))
                                    Spacer(Modifier.width(6.dp))
                                    Text(tr.trainNo, fontWeight = FontWeight.Bold)
                                    Spacer(Modifier.width(6.dp))
                                    Text(tr.name, maxLines = 1, style = MaterialTheme.typography.bodySmall, modifier = Modifier.widthIn(max = 120.dp))
                                }
                            }
                        }
                    }
                }
                Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)) {
                    Text(
                        "${vm.trains.size} ${t("trains on map")}" + (if (vm.missing > 0) " · ${vm.missing} ${t("could not be placed")}" else "") +
                            " · ${t("Positions are estimated from NTES reports")} · " + (if (satellite) "Imagery © Esri" else "© OpenStreetMap") + if (rails) ", OpenRailwayMap" else "",
                        Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }

    if (pickStation) StationSearchDialog(recentStations, onPick = { s ->
        pickStation = false; fitDone = false; selected = null
        nav.addSearch(RecentSearch("station", s.name, "", s.code, ""))
        vm.showStation(s.code, s.name)
        StationDb.latLon(s.code)?.let { mapView.controller.setZoom(9.0); mapView.controller.setCenter(GeoPoint(it.first, it.second)) }
    }, onDismiss = { pickStation = false })
}

@Composable
private fun MapToggle(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, on: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(10.dp), color = if (on) Indigo else Color.Transparent) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(16.dp), tint = if (on) Color.White else MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.width(5.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = if (on) Color.White else MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun TrainCard(tr: MapTrain, onLive: () -> Unit, onCenter: () -> Unit, onClose: () -> Unit) {
    Surface(shape = RoundedCornerShape(18.dp), shadowElevation = 8.dp, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CodeBadge(tr.trainNo)
                Spacer(Modifier.width(8.dp))
                Text(tr.name, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, t("Close")) }
            }
            Text(tr.headline, fontWeight = FontWeight.SemiBold)
            if (tr.nextName != null) Text("${t("Next")}: ${tr.nextName}" + (tr.nextEta?.let { " · ETA $it" } ?: ""), style = MaterialTheme.typography.bodySmall)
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
                OutlinedButton(onClick = onCenter, modifier = Modifier.weight(1f)) { Icon(Icons.Default.CenterFocusStrong, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("Center")) }
                Button(onClick = onLive, modifier = Modifier.weight(1f)) { Icon(Icons.Default.Timeline, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("Live status")) }
            }
        }
    }
}

package com.livechart.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.livechart.app.data.safely
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

/** Train speed from the phone's GPS: a dial, a 3-minute graph, and trip figures. Nothing leaves the phone. */
@SuppressLint("MissingPermission")
@Composable
fun SpeedometerScreen(nav: MainViewModel) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(hasFineLocation(ctx)) }
    val locate = rememberLocationEnabler()
    LaunchedEffect(Unit) { locate.request { granted = it } }
    var speed by remember { mutableFloatStateOf(0f) }
    var max by remember { mutableFloatStateOf(0f) }
    var distance by remember { mutableFloatStateOf(0f) }
    var movingMs by remember { mutableLongStateOf(0L) }
    var accuracy by remember { mutableFloatStateOf(0f) }
    var lastFixAt by remember { mutableLongStateOf(0L) }
    var paused by remember { mutableStateOf(false) }
    val history = remember { mutableStateListOf<Float>() }
    var last by remember { mutableStateOf<Location?>(null) }

    // The screen stays on while this is open (people watch it from a window seat).
    val view = LocalView.current
    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }

    if (granted) DisposableEffect(paused) {
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val listener = LocationListener { loc ->
            if (paused) return@LocationListener
            val p = last
            val raw = if (loc.hasSpeed()) loc.speed * 3.6f else p?.let {
                val dt = (loc.time - it.time) / 1000f
                if (dt > 0) it.distanceTo(loc) / dt * 3.6f else 0f
            } ?: 0f
            // Rough fixes jump around: smoothed, and ignored when the position is very uncertain.
            val good = loc.accuracy < 60
            val v = if (!good) speed else if (raw < 2f) 0f else speed * 0.6f + raw * 0.4f
            speed = v
            if (good && v > max) max = v
            if (p != null && good && loc.accuracy < 40) {
                val d = p.distanceTo(loc)
                if (d < 2000) distance += d
                if (v >= 3f) movingMs += (loc.time - p.time).coerceIn(0, 10_000)
            }
            accuracy = loc.accuracy
            lastFixAt = System.currentTimeMillis()
            last = loc
            history += v
            if (history.size > 180) history.removeAt(0)
        }
        if (!paused) safely { lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener) }
        onDispose { lm.removeUpdates(listener) }
    }
    // "No GPS signal" when fixes stop coming (tunnels, cuttings, middle of the coach).
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(2000); tick++ } }
    val stale = remember(tick, lastFixAt) { lastFixAt > 0 && System.currentTimeMillis() - lastFixAt > 10_000 }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        GradientTopBar(t("Speedometer"), t("Train speed from your phone's GPS"), onBack = { nav.back() })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (!granted) {
                Text(t("The speedometer uses your phone's GPS. Location stays on the phone."))
                Button(onClick = { locate.request { granted = it } }) { Text(t("Turn on location")) }
                return@Column
            }
            Dial(speed, max, Modifier.size(270.dp))
            Text(
                when {
                    paused -> t("Paused")
                    lastFixAt == 0L -> t("Waiting for GPS… sit near a window.")
                    stale -> t("No GPS signal right now (tunnel or deep in the coach). Showing the last speed.")
                    else -> "${t("GPS accuracy")} ±${accuracy.toInt()} m" + if (accuracy > 30) " · " + t("weak, move nearer a window") else ""
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (stale || accuracy > 30) Brand.amber else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SectionCard {
                Text(t("Last 3 minutes"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SpeedGraph(history.toList(), Modifier.fillMaxWidth().height(90.dp).padding(top = 6.dp))
            }
            val hours = movingMs / 3_600_000f
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Figure("%.0f".format(max), t("Max km/h"), Modifier.weight(1f))
                Figure(if (hours > 0.005f) "%.0f".format(distance / 1000f / hours) else "–", t("Avg km/h"), Modifier.weight(1f))
                Figure("%.1f".format(distance / 1000f), "km", Modifier.weight(1f))
                Figure("%d:%02d".format(movingMs / 3_600_000, movingMs / 60_000 % 60), t("Moving"), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { paused = !paused; last = null }) { Text(if (paused) t("Resume") else t("Pause")) }
                OutlinedButton(onClick = { max = 0f; distance = 0f; movingMs = 0L; last = null; history.clear() }) { Text(t("Reset")) }
            }
            Text(t("Average speed counts only the time the train was moving."), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A 240° dial up to 160 km/h with ticks every 20, the speed as a coloured arc and the top speed as a mark. */
@Composable
private fun Dial(speed: Float, max: Float, modifier: Modifier) {
    val track = MaterialTheme.colorScheme.outlineVariant
    val text = MaterialTheme.colorScheme.onSurface
    val col = when { speed < 60 -> Brand.green; speed < 110 -> Brand.blue; else -> Brand.peach }
    val spoken = t("{0} km/h").withArgs("%.0f".format(speed))
    Box(modifier.semantics { contentDescription = spoken }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = size.minDimension * 0.07f
            val inset = stroke / 2 + 8f
            val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
            val tl = Offset(inset, inset)
            drawArc(track, 150f, 240f, false, tl, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            drawArc(col, 150f, 240f * (speed / 160f).coerceIn(0f, 1f), false, tl, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            val c = Offset(size.width / 2, size.height / 2)
            val r = arcSize.width / 2
            for (v in 0..160 step 20) {
                val a = Math.toRadians(150.0 + 240.0 * v / 160)
                val p1 = Offset(c.x + (r - stroke * 1.1f) * cos(a).toFloat(), c.y + (r - stroke * 1.1f) * sin(a).toFloat())
                val p2 = Offset(c.x + (r - stroke * 1.8f) * cos(a).toFloat(), c.y + (r - stroke * 1.8f) * sin(a).toFloat())
                drawLine(text.copy(alpha = 0.5f), p1, p2, strokeWidth = 4f)
            }
            if (max > 0) {
                val a = Math.toRadians(150.0 + 240.0 * (max / 160f).coerceIn(0f, 1f))
                drawCircle(Brand.red, stroke * 0.32f, Offset(c.x + r * cos(a).toFloat(), c.y + r * sin(a).toFloat()))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("%.0f".format(speed), fontSize = 72.sp, fontWeight = FontWeight.ExtraBold, color = col)
            Text("km/h", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SpeedGraph(values: List<Float>, modifier: Modifier) {
    val col = Brand.blue
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier) {
        val top = (values.maxOrNull() ?: 0f).coerceAtLeast(40f) * 1.1f
        for (k in 1..3) drawLine(grid, Offset(0f, size.height * k / 4), Offset(size.width, size.height * k / 4), strokeWidth = 1f)
        if (values.size < 2) return@Canvas
        val step = size.width / 179f
        val x0 = size.width - step * (values.size - 1)
        val path = Path()
        values.forEachIndexed { i, v ->
            val x = x0 + i * step
            val y = size.height - size.height * (v / top)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, col, style = Stroke(4f, cap = StrokeCap.Round))
    }
}

@Composable
private fun Figure(value: String, label: String, modifier: Modifier) {
    Surface(modifier, shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp) {
        Column(Modifier.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

private fun hasFineLocation(ctx: Context) =
    androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED

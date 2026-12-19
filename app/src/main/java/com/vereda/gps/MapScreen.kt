package com.vereda.gps

import android.graphics.Canvas
import android.graphics.Color as AColor
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.RectF
import android.view.MotionEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.cachemanager.CacheManager
import org.osmdroid.tileprovider.modules.SqlTileWriter
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.Projection
import org.osmdroid.views.overlay.Overlay
import java.util.Locale
import kotlin.math.hypot

/** Recuerda la posición del mapa al cambiar de pestaña. */
object MapMemory { var lat = 20.0; var lon = -88.0; var zoom = 5.0; var centered = false }

class Layer(val id: String, val name: String, val desc: String, val source: OnlineTileSourceBase, val bulk: Boolean)

object Layers {
    private val esri = object : OnlineTileSourceBase(
        "EsriWorldImagery", 0, 19, 256, "",
        arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/"),
        "Esri, Maxar, Earthstar Geographics"
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String =
            baseUrl + MapTileIndex.getZoom(pMapTileIndex) + "/" + MapTileIndex.getY(pMapTileIndex) + "/" + MapTileIndex.getX(pMapTileIndex)
    }
    private val hot = XYTileSource(
        "HOT", 0, 19, 256, ".png",
        arrayOf("https://a.tile.openstreetmap.fr/hot/", "https://b.tile.openstreetmap.fr/hot/", "https://c.tile.openstreetmap.fr/hot/"),
        "© OpenStreetMap, HOT"
    )
    val all = listOf(
        Layer("osm", "Calles (OpenStreetMap)", "Mapa general de calles y lugares", TileSourceFactory.MAPNIK, false),
        Layer("topo", "Topográfico (OpenTopoMap)", "Curvas de nivel y relieve", TileSourceFactory.OpenTopo, true),
        Layer("sat", "Satélite (Esri)", "Imágenes satelitales", esri, true),
        Layer("hot", "Humanitario (HOT)", "Calles con estilo claro, útil en campo", hot, true)
    )
    fun byId(id: String): Layer = all.firstOrNull { it.id == id } ?: all[0]
}

class GLine(val label: String, val lat: Double, val lon: Double, val dist: Double, val bearing: Double, val line: Boolean)
class GRow(val key: String, val name: String, val lines: List<GLine>, val extra: String? = null)

fun guideRows(fix: Fix?, shown: Set<String>, search: LatLon?, points: List<Waypoint>, routes: List<Route>): List<GRow> {
    val rows = ArrayList<GRow>()
    fun mk(label: String, lat: Double, lon: Double, line: Boolean): GLine? {
        val f = fix ?: return null
        return GLine(label, lat, lon, Geo.haversine(f.lat, f.lon, lat, lon), Geo.bearing(f.lat, f.lon, lat, lon), line)
    }
    for (k in shown) {
        if (k.startsWith("p")) {
            val p = points.firstOrNull { "p${it.id}" == k } ?: continue
            rows.add(GRow(k, p.name, listOfNotNull(mk("", p.lat, p.lon, true))))
        } else {
            val r = routes.firstOrNull { "r${it.id}" == k } ?: continue
            val closed = r.polygon && r.pts.size >= 3
            val near = if (fix != null) Geo.nearestOnRoute(fix.lat, fix.lon, if (closed) r.pts + r.pts.first() else r.pts) else null
            val extra = if (!closed) null else "Área: " + Geo.fmtArea(Geo.areaM2(r.pts)) +
                    (if (fix == null) "" else if (Geo.contains(r.pts, fix.lat, fix.lon)) " · estás dentro" else " · estás fuera")
            rows.add(GRow(k, r.name, listOfNotNull(
                mk(if (closed) "Primer vértice" else "Inicio", r.pts.first().lat, r.pts.first().lon, false),
                near?.let { mk(if (closed) "Borde más cercano" else "Más cercano", it.lat, it.lon, true) }
            ), extra))
        }
    }
    if (search != null) rows.add(GRow("g", "Ubicación buscada", listOfNotNull(mk("", search.lat, search.lon, true))))
    return rows
}

class MapData(
    val fix: Fix? = null, val headingTrue: Float? = null,
    val routes: List<Route> = emptyList(), val points: List<Waypoint> = emptyList(),
    val rec: List<Pt> = emptyList(), val lines: List<Pair<LatLon, LatLon>> = emptyList(), val search: LatLon? = null
)

/** Dibuja rutas, puntos, líneas de guía, tu posición y hacia dónde miras. */
class VeredaOverlay(private val density: Float) : Overlay() {
    @Volatile var data = MapData()
    private val gp = GeoPoint(0.0, 0.0)
    private val pt = Point()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()

    private fun dp(v: Float) = v * density
    private fun xy(pj: Projection, lat: Double, lon: Double): Point { gp.setCoords(lat, lon); return pj.toPixels(gp, pt) }

    private fun poly(c: Canvas, pj: Projection, pts: List<Pt>, closed: Boolean = false) {
        if (pts.size < 2) return
        path.reset()
        for (i in pts.indices) {
            val p = xy(pj, pts[i].lat, pts[i].lon)
            if (i == 0) path.moveTo(p.x.toFloat(), p.y.toFloat()) else path.lineTo(p.x.toFloat(), p.y.toFloat())
        }
        if (closed && pts.size >= 3) {
            path.close()
            val style = paint.style; val color = paint.color
            paint.style = Paint.Style.FILL; paint.color = AColor.argb(70, 29, 111, 216)
            c.drawPath(path, paint)
            paint.style = style; paint.color = color
        }
        c.drawPath(path, paint)
    }

    private fun label(c: Canvas, s: String, x: Float, y: Float) {
        text.textSize = dp(13f)
        text.style = Paint.Style.STROKE; text.strokeWidth = dp(3f); text.color = AColor.parseColor("#0D1B20")
        c.drawText(s, x, y, text)
        text.style = Paint.Style.FILL; text.color = AColor.WHITE
        c.drawText(s, x, y, text)
    }

    override fun draw(c: Canvas, pj: Projection) {
        val d = data
        paint.strokeCap = Paint.Cap.ROUND; paint.strokeJoin = Paint.Join.ROUND
        paint.style = Paint.Style.STROKE; paint.pathEffect = null

        paint.strokeWidth = dp(4f); paint.color = AColor.parseColor("#1D6FD8")
        for (r in d.routes) poly(c, pj, r.pts, r.polygon)

        paint.strokeWidth = dp(5f); paint.color = AColor.parseColor("#FF4F8B")
        poly(c, pj, d.rec)

        paint.strokeWidth = dp(2f); paint.color = AColor.parseColor("#F2C14E")
        paint.pathEffect = DashPathEffect(floatArrayOf(dp(8f), dp(8f)), 0f)
        for ((a, b) in d.lines) {
            val p1 = xy(pj, a.lat, a.lon); val x1 = p1.x.toFloat(); val y1 = p1.y.toFloat()
            val p2 = xy(pj, b.lat, b.lon)
            c.drawLine(x1, y1, p2.x.toFloat(), p2.y.toFloat(), paint)
        }
        paint.pathEffect = null

        for (p in d.points) {
            val q = xy(pj, p.lat, p.lon); val x = q.x.toFloat(); val y = q.y.toFloat()
            paint.style = Paint.Style.FILL; paint.color = AColor.parseColor("#FF4F8B"); c.drawCircle(x, y, dp(7f), paint)
            paint.style = Paint.Style.STROKE; paint.strokeWidth = dp(2f); paint.color = AColor.WHITE; c.drawCircle(x, y, dp(7f), paint)
            label(c, p.name, x + dp(11f), y + dp(5f))
        }

        d.search?.let { s ->
            val q = xy(pj, s.lat, s.lon); val x = q.x.toFloat(); val y = q.y.toFloat()
            paint.style = Paint.Style.FILL; paint.color = AColor.parseColor("#F2C14E"); c.drawCircle(x, y, dp(9f), paint)
            paint.style = Paint.Style.STROKE; paint.strokeWidth = dp(3f); paint.color = AColor.parseColor("#0D1B20"); c.drawCircle(x, y, dp(9f), paint)
            label(c, "Ubicación buscada", x + dp(13f), y + dp(5f))
        }

        d.fix?.let { f ->
            val q = xy(pj, f.lat, f.lon); val x = q.x.toFloat(); val y = q.y.toFloat()
            val acc = pj.metersToPixels(f.acc)
            paint.style = Paint.Style.FILL; paint.color = AColor.argb(30, 42, 127, 255); c.drawCircle(x, y, acc, paint)
            paint.style = Paint.Style.STROKE; paint.strokeWidth = dp(1f); paint.color = AColor.argb(160, 42, 127, 255); c.drawCircle(x, y, acc, paint)
            d.headingTrue?.let { h ->
                val rr = dp(44f); rect.set(x - rr, y - rr, x + rr, y + rr)
                paint.style = Paint.Style.FILL; paint.color = AColor.argb(115, 42, 127, 255)
                c.drawArc(rect, h - 90f - 25f, 50f, true, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = dp(1f); paint.color = AColor.argb(230, 42, 127, 255)
                c.drawArc(rect, h - 90f - 25f, 50f, true, paint)
            }
            paint.style = Paint.Style.FILL; paint.color = AColor.WHITE; c.drawCircle(x, y, dp(11f), paint)
            paint.color = AColor.parseColor("#2A7FFF"); c.drawCircle(x, y, dp(8f), paint)
        }
    }
}

@Composable
fun MapScreen() {
    val ctx = LocalContext.current
    val density = ctx.resources.displayMetrics.density
    val fix by Gps.fix.collectAsState()
    val headingMag by Compass.heading.collectAsState()
    val points by AppState.points.collectAsState()
    val routes by AppState.routes.collectAsState()
    val shown by AppState.shown.collectAsState()
    val search by AppState.search.collectAsState()
    val follow by AppState.follow.collectAsState()
    val layerId by AppState.layer.collectAsState()
    val cmd by AppState.mapCmd.collectAsState()
    val rec by Recorder.state.collectAsState()

    val mapRef = remember { mutableStateOf<MapView?>(null) }
    val overlay = remember { VeredaOverlay(density) }
    val version = remember { mutableStateOf(0) }
    val sheetOpen = remember { mutableStateOf(false) }
    var pickLayer by remember { mutableStateOf(false) }
    var gotoOpen by remember { mutableStateOf(false) }
    var pendingSave by remember { mutableStateOf<LatLon?>(null) }

    val decl = fix?.let { Declination.at(it.lat, it.lon) } ?: 0.0
    val headTrue = headingMag?.let { Geo.norm(it + decl).toFloat() }
    val rows = guideRows(fix, shown, search, points, routes)
    val f0 = fix
    val lines = if (f0 == null) emptyList() else rows.flatMap { r -> r.lines.filter { it.line }.map { LatLon(f0.lat, f0.lon) to LatLon(it.lat, it.lon) } }
    val data = MapData(
        fix, headTrue,
        routes.filter { "r${it.id}" in shown }, points.filter { "p${it.id}" in shown },
        rec?.pts ?: emptyList(), lines, search
    )

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { c ->
                MapView(c).also { mv ->
                    mv.setMultiTouchControls(true)
                    mv.zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                    mv.isTilesScaledToDpi = true
                    mv.minZoomLevel = 3.0
                    mv.setTileSource(Layers.byId(AppState.layer.value).source)
                    mv.controller.setZoom(MapMemory.zoom)
                    mv.controller.setCenter(GeoPoint(MapMemory.lat, MapMemory.lon))
                    mv.overlays.add(overlay)
                    val saveCam = {
                        MapMemory.lat = mv.mapCenter.latitude; MapMemory.lon = mv.mapCenter.longitude; MapMemory.zoom = mv.zoomLevelDouble
                        if (sheetOpen.value) version.value++
                    }
                    mv.addMapListener(object : MapListener {
                        override fun onScroll(event: ScrollEvent?): Boolean { saveCam(); return false }
                        override fun onZoom(event: ZoomEvent?): Boolean { saveCam(); return false }
                    })
                    var sx = 0f; var sy = 0f
                    mv.setOnTouchListener { _, ev ->
                        when (ev.actionMasked) {
                            MotionEvent.ACTION_DOWN -> { sx = ev.x; sy = ev.y }
                            MotionEvent.ACTION_MOVE -> if (ev.pointerCount == 1 && hypot(ev.x - sx, ev.y - sy) > 24f * density && AppState.follow.value) AppState.follow.value = false
                        }
                        false
                    }
                    mv.onResume()
                    mapRef.value = mv
                }
            },
            update = { mv -> overlay.data = data; mv.invalidate() },
            onRelease = { mv ->
                MapMemory.lat = mv.mapCenter.latitude; MapMemory.lon = mv.mapCenter.longitude; MapMemory.zoom = mv.zoomLevelDouble
                mapRef.value = null
                mv.onPause(); mv.onDetach()
            }
        )

        LaunchedEffect(layerId, mapRef.value) {
            mapRef.value?.let { mv -> mv.setTileSource(Layers.byId(layerId).source); mv.invalidate() }
        }
        LaunchedEffect(cmd, mapRef.value) {
            val mv = mapRef.value; val c = cmd
            if (mv != null && c != null) {
                when (c) {
                    is MapCmd.CenterOn -> {
                        mv.controller.setCenter(GeoPoint(c.lat, c.lon))
                        if (c.minZoom != null && mv.zoomLevelDouble < c.minZoom) mv.controller.setZoom(c.minZoom)
                    }
                    is MapCmd.FitTo -> {
                        val bb = BoundingBox.fromGeoPoints(c.pts.map { GeoPoint(it.lat, it.lon) })
                        if (bb.latitudeSpan < 1e-5 && bb.longitudeSpan < 1e-5) { mv.controller.setCenter(bb.centerWithDateLine); mv.controller.setZoom(17.0) }
                        else mv.zoomToBoundingBox(bb.increaseByScale(1.4f), true)
                    }
                }
                AppState.mapCmd.value = null
            }
        }
        LaunchedEffect(fix, follow, mapRef.value) {
            val mv = mapRef.value; val f = fix
            if (mv != null && f != null) {
                if (!MapMemory.centered) {
                    mv.controller.setZoom(16.0); mv.controller.setCenter(GeoPoint(f.lat, f.lon)); MapMemory.centered = true
                } else if (follow) mv.controller.animateTo(GeoPoint(f.lat, f.lon))
            }
        }

        // Coordenadas actuales
        val cf = fix
        val u = cf?.let { Geo.toUtm(it.lat, it.lon) }
        Box(Modifier.align(Alignment.TopStart).padding(10.dp).background(C.bg.copy(alpha = 0.9f), Shape6).border(BorderStroke(1.dp, C.line), Shape6).padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(
                if (cf == null || u == null) "Esperando GPS…"
                else String.format(Locale.US, "%.6f, %.6f\n%d%s %.0f E %.0f N", cf.lat, cf.lon, u.zone, u.band, u.easting, u.northing),
                color = C.text, fontFamily = Mono, fontSize = 12.sp, lineHeight = 17.sp
            )
        }

        GuideCard(rows, headTrue, decl, Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 66.dp))

        // Botones de la derecha
        Column(Modifier.align(Alignment.TopEnd).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.End) {
            MapBtn("Yo") {
                val f = fix
                if (f == null) AppState.toast("Aún no hay posición GPS") else AppState.mapCmd.value = MapCmd.CenterOn(f.lat, f.lon, 16.0)
            }
            MapBtn("Seguir", on = follow) { AppState.follow.value = !follow }
            MapBtn("Capas") { pickLayer = true }
            MapBtn("Ir a") { gotoOpen = true }
        }

        // Zoom, abajo a la derecha
        Column(Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MapBtn("+", Modifier.width(48.dp)) { mapRef.value?.controller?.zoomIn() }
            MapBtn("−", Modifier.width(48.dp)) { mapRef.value?.controller?.zoomOut() }
        }

        // Atribución
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(C.bg.copy(alpha = 0.75f)).padding(horizontal = 8.dp, vertical = 2.dp)) {
            Text(Layers.byId(layerId).source.copyrightNotice ?: "", color = C.mute, fontSize = 10.sp)
        }

        if (!sheetOpen.value) {
            MapBtn("Mapa sin conexión", Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = 28.dp)) { sheetOpen.value = true }
        } else {
            OfflineSheet(mapRef, version, { sheetOpen.value = false }, Modifier.align(Alignment.BottomCenter))
        }
    }

    if (pickLayer) PickDialog("Tipo de mapa", Layers.all.map { Opt(it.id, it.name, it.desc) }, layerId) { id -> pickLayer = false; if (id != null) AppState.setLayer(id) }
    if (gotoOpen) GotoDialog(fix) { res ->
        gotoOpen = false
        if (res != null) { if (res.second) pendingSave = res.first else AppState.setSearch(res.first.lat, res.first.lon) }
    }
    pendingSave?.let { ll ->
        PromptDialog("Nombre del punto", "Punto ${points.size + 1}") { name ->
            pendingSave = null
            if (name != null) { AppState.addPoint(name, ll.lat, ll.lon, null, null); AppState.toast("Punto guardado") }
        }
    }
}

@Composable
fun MapBtn(text: String, modifier: Modifier = Modifier, on: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier
            .defaultMinSize(minWidth = 56.dp, minHeight = 46.dp)
            .background(if (on) C.flag else C.bg, Shape6)
            .border(BorderStroke(1.dp, if (on) C.flag else C.line), Shape6)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, color = if (on) C.flagInk else C.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
fun GuideCard(rows: List<GRow>, headTrue: Float?, decl: Double, modifier: Modifier) {
    if (rows.isEmpty()) return
    Column(
        modifier.widthIn(max = 300.dp).fillMaxWidth(0.72f).heightIn(max = 320.dp)
            .background(C.bg.copy(alpha = 0.94f), Shape6).border(BorderStroke(1.dp, C.line), Shape6)
            .verticalScroll(rememberScrollState()).padding(8.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("En el mapa", color = C.mute, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            SmallLink("Quitar todo") { AppState.hideAll() }
        }
        rows.forEach { row ->
            Box(Modifier.fillMaxWidth().padding(top = 6.dp).height(1.dp).background(C.line))
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(row.name, color = C.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f).clickable { AppState.focusOn(row.key) })
                Box(Modifier.size(34.dp).border(BorderStroke(1.dp, C.line), RoundedCornerShapeSmall).clickable { AppState.hide(row.key) }, contentAlignment = Alignment.Center) {
                    Text("✕", color = C.text, fontSize = 15.sp)
                }
            }
            row.extra?.let { Text(it, color = C.flag, fontSize = 12.sp) }
            if (row.lines.isEmpty()) Text("Esperando señal GPS…", color = C.mute, fontSize = 12.sp)
            row.lines.forEach { l ->
                Row(Modifier.padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.width(22.dp), contentAlignment = Alignment.Center) {
                        if (headTrue != null) Text("↑", color = C.warn, fontSize = 20.sp, modifier = Modifier.rotate((l.bearing - headTrue).toFloat()))
                    }
                    Column {
                        Text(
                            (if (l.label.isNotEmpty()) l.label + ": " else "") + Geo.fmtDist(l.dist) + " · " +
                                    Math.round(Geo.norm(l.bearing - decl)) % 360 + "° mag " + Geo.card(l.bearing),
                            color = C.text, fontFamily = Mono, fontSize = 13.sp
                        )
                        Text("${Math.round(l.bearing) % 360}° verdadero", color = C.mute, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

private val RoundedCornerShapeSmall = androidx.compose.foundation.shape.RoundedCornerShape(4.dp)

private const val MAX_TILES = 2500

@Composable
fun OfflineSheet(mapRef: MutableState<MapView?>, version: MutableState<Int>, onClose: () -> Unit, modifier: Modifier) {
    val ctx = LocalContext.current
    val layerId by AppState.layer.collectAsState()
    val layer = Layers.byId(layerId)
    var maxZ by remember { mutableStateOf(16) }
    var done by remember { mutableStateOf(0) }
    var total by remember { mutableStateOf(0) }
    var running by remember { mutableStateOf<CacheManager.CacheManagerTask?>(null) }
    var cached by remember { mutableStateOf(-1L) }
    var askClear by remember { mutableStateOf(false) }

    val mv = mapRef.value
    val ver = version.value
    val zMin = if (mv == null) 0 else Math.round(mv.zoomLevelDouble).toInt().coerceAtLeast(layer.source.minimumZoomLevel)
    val zMax = minOf(maxZ, layer.source.maximumZoomLevel)
    val est = remember(ver, zMin, zMax, layerId, mv) {
        if (mv != null && layer.bulk && zMax >= zMin) {
            try { CacheManager(mv).possibleTilesInArea(mv.boundingBox, zMin, zMax) } catch (e: Exception) { 0 }
        } else 0
    }

    LaunchedEffect(running == null, layerId) {
        cached = withContext(Dispatchers.IO) {
            try { val w = SqlTileWriter(); val n = w.getRowCount(null); w.onDetach(); n } catch (e: Exception) { -1L }
        }
    }

    Column(
        modifier.fillMaxWidth().background(C.panel).border(BorderStroke(1.dp, C.line)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Mapa sin conexión", color = C.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text("Capa: ${layer.name}", color = C.flag, fontSize = 13.sp)
        if (!layer.bulk) {
            Text(
                "Esta capa no permite descargas masivas (política de OpenStreetMap). Las zonas que ya viste se guardan solas. Para calles sin conexión usa la capa «Humanitario (HOT)».",
                color = C.mute, fontSize = 13.sp, lineHeight = 18.sp
            )
        } else {
            Text("Descarga el área que ves en pantalla. Acércate a la zona de trabajo antes de descargar.", color = C.mute, fontSize = 13.sp, lineHeight = 18.sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Detalle hasta", color = C.text, fontSize = 14.sp)
                listOf(14, 15, 16, 17).forEach { z ->
                    Btn("$z", small = true, kind = if (maxZ == z) BtnKind.Primary else BtnKind.Normal) { maxZ = z }
                }
            }
            val over = est > MAX_TILES
            Text(
                if (over) "Área demasiado grande. Acércate más o elige menos detalle." else "$est teselas · aprox. ${String.format(Locale.US, "%.1f", est * 0.02)} MB",
                color = if (over) C.bad else C.text, fontFamily = Mono, fontSize = 13.sp
            )
            if (running != null) LinearProgressIndicator(progress = { if (total > 0) done / total.toFloat() else 0f }, modifier = Modifier.fillMaxWidth())
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (layer.bulk) {
                if (running == null) Btn("Descargar", small = true, kind = BtnKind.Primary, enabled = mv != null && est in 1..MAX_TILES) {
                    val m = mv ?: return@Btn
                    total = est; done = 0
                    try {
                        running = CacheManager(m).downloadAreaAsyncNoUI(ctx, m.boundingBox, zMin, zMax, object : CacheManager.CacheManagerCallback {
                            override fun onTaskComplete() { running = null; AppState.toast("Mapa descargado") }
                            override fun onTaskFailed(errors: Int) { running = null; AppState.toast("Descarga lista, $errors teselas fallaron") }
                            override fun updateProgress(progress: Int, currentZoomLevel: Int, zoomMin: Int, zoomMax: Int) { done = progress }
                            override fun downloadStarted() {}
                            override fun setPossibleTilesInArea(total: Int) {}
                        })
                    } catch (e: Exception) { AppState.toast("Esta capa no permite descargas") }
                } else Btn("Cancelar", small = true) { running?.cancel(true); running = null; AppState.toast("Descarga cancelada") }
            }
            Btn("Borrar mapas", small = true, kind = BtnKind.Danger) { askClear = true }
            Btn("Cerrar", small = true) { onClose() }
        }
        Text(if (cached >= 0) "Guardadas en el dispositivo: $cached teselas (todas las capas)" else "", color = C.mute, fontFamily = Mono, fontSize = 12.sp)
    }

    if (askClear) ConfirmDialog("¿Borrar todos los mapas guardados?", "Borrar") { ok ->
        askClear = false
        if (ok) {
            val w = SqlTileWriter(); w.purgeCache(); w.onDetach()
            mapRef.value?.invalidate()
            cached = 0; AppState.toast("Mapas borrados")
        }
    }
}

/** Resultado: (coordenadas, guardar como punto). */
@Composable
fun GotoDialog(fix: Fix?, onClose: (Pair<LatLon, Boolean>?) -> Unit) {
    var mode by remember { mutableStateOf("geo") }
    val u = remember { fix?.let { Geo.toUtm(it.lat, it.lon) } }
    var lat by remember { mutableStateOf(fix?.let { String.format(Locale.US, "%.6f", it.lat) } ?: "") }
    var lon by remember { mutableStateOf(fix?.let { String.format(Locale.US, "%.6f", it.lon) } ?: "") }
    var zone by remember { mutableStateOf(u?.let { "${it.zone}${it.band}" } ?: "") }
    var hemNorth by remember { mutableStateOf(true) }
    var east by remember { mutableStateOf(u?.let { Math.round(it.easting).toString() } ?: "") }
    var north by remember { mutableStateOf(u?.let { Math.round(it.northing).toString() } ?: "") }
    var err by remember { mutableStateOf("") }

    fun num(s: String) = s.trim().replace(" ", "").replace(',', '.').toDoubleOrNull()

    fun read(): LatLon? {
        if (mode == "geo") {
            val la = Geo.parseCoord(lat); val lo = Geo.parseCoord(lon)
            if (la.isNaN() || Math.abs(la) > 90) { err = "Latitud no válida. Usa grados decimales (19.902723) o grados, minutos y segundos."; return null }
            if (lo.isNaN() || Math.abs(lo) > 180) { err = "Longitud no válida. Usa grados decimales (-88.815163) o grados, minutos y segundos."; return null }
            return LatLon(la, lo)
        }
        val m = Regex("^(\\d{1,2})\\s*([C-HJ-NP-X])?$").find(zone.trim().uppercase())
        val z = m?.groupValues?.get(1)?.toIntOrNull()
        if (m == null || z == null || z < 1 || z > 60) { err = "Zona no válida. Escribe el número y la letra, por ejemplo 16Q."; return null }
        val letter = m.groupValues[2]
        val isNorth = if (letter.isNotEmpty()) letter[0] >= 'N' else hemNorth
        val e = num(east); val n = num(north)
        if (e == null || e < 100000 || e > 900000) { err = "Este no válido: debe estar entre 100000 y 900000."; return null }
        if (n == null || n < 0 || n > 10000000) { err = "Norte no válido: debe estar entre 0 y 10000000."; return null }
        return Geo.fromUtm(z, isNorth, e, n)
    }

    AlertDialog(
        onDismissRequest = { onClose(null) },
        containerColor = C.panel,
        title = { Text("Ir a una ubicación", color = C.text) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Btn("Geográficas", Modifier.weight(1f), kind = if (mode == "geo") BtnKind.Primary else BtnKind.Normal, small = true) { mode = "geo"; err = "" }
                    Btn("UTM", Modifier.weight(1f), kind = if (mode == "utm") BtnKind.Primary else BtnKind.Normal, small = true) { mode = "utm"; err = "" }
                }
                if (mode == "geo") {
                    OutlinedTextField(lat, { lat = it }, label = { Text("Latitud") }, singleLine = true, modifier = Modifier.fillMaxWidth(), placeholder = { Text("19.902723") })
                    OutlinedTextField(lon, { lon = it }, label = { Text("Longitud") }, singleLine = true, modifier = Modifier.fillMaxWidth(), placeholder = { Text("-88.815163") })
                    Text("También acepta grados, minutos y segundos: 19°54'09.8\"N", color = C.mute, fontSize = 12.sp)
                } else {
                    OutlinedTextField(zone, { zone = it }, label = { Text("Zona (con letra)") }, singleLine = true, modifier = Modifier.fillMaxWidth(), placeholder = { Text("16Q") })
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Si no escribes la letra:", color = C.mute, fontSize = 13.sp)
                        Btn("Norte", small = true, kind = if (hemNorth) BtnKind.Primary else BtnKind.Normal) { hemNorth = true }
                        Btn("Sur", small = true, kind = if (!hemNorth) BtnKind.Primary else BtnKind.Normal) { hemNorth = false }
                    }
                    OutlinedTextField(east, { east = it }, label = { Text("Este (m)") }, singleLine = true, modifier = Modifier.fillMaxWidth(), placeholder = { Text("309983") })
                    OutlinedTextField(north, { north = it }, label = { Text("Norte (m)") }, singleLine = true, modifier = Modifier.fillMaxWidth(), placeholder = { Text("2201742") })
                }
                if (err.isNotEmpty()) Text(err, color = C.bad, fontSize = 14.sp)
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = { read()?.let { onClose(it to true) } }) { Text("Guardar punto", color = C.text) }
                TextButton(onClick = { read()?.let { onClose(it to false) } }) { Text("Ir al mapa", color = C.flag) }
            }
        },
        dismissButton = { TextButton(onClick = { onClose(null) }) { Text("Cancelar", color = C.mute) } }
    )
}

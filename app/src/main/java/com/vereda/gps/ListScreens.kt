package com.vereda.gps

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val dateFmt get() = SimpleDateFormat("dd/MM/yy HH:mm:ss", Locale.getDefault())
private fun fmtDate(t: Long) = dateFmt.format(Date(t))

/** Qué se va a exportar. */
class ExportReq(val kind: String, val points: List<Waypoint>, val routes: List<Route>, val base: String)

@Composable
private fun ExportAndImport(req: ExportReq?, onClear: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    if (req != null) {
        PickDialog("Exportar como", Format.values().map { Opt(it.name, it.label, it.desc) }) { id ->
            onClear()
            if (id != null) scope.launch {
                try {
                    val f = withContext(Dispatchers.Default) { Formats.build(Format.valueOf(id), req.kind, req.points, req.routes, req.base) }
                    Share.file(ctx, f)
                } catch (e: Exception) { AppState.toast("No se pudo crear el archivo") }
            }
        }
    }
}

@Composable
private fun rememberImporter(): () -> Unit {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0) }
                val imp = withContext(Dispatchers.Default) { Formats.import("", bytes) }
                if (imp.points.isEmpty() && imp.routes.isEmpty()) AppState.toast("No se encontraron puntos ni rutas en el archivo")
                else { AppState.addImported(imp); AppState.toast("Importados: ${imp.points.size} puntos y ${imp.routes.size} rutas") }
            } catch (e: IllegalArgumentException) { AppState.toast(e.message ?: "No se pudo importar el archivo")
            } catch (e: Exception) { AppState.toast("No se pudo importar el archivo") }
        }
    }
    return { launcher.launch(arrayOf("*/*")) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PointsScreen() {
    val points by AppState.points.collectAsState()
    val shown by AppState.shown.collectAsState()
    val clipboard = LocalClipboardManager.current
    val doImport = rememberImporter()
    var export by remember { mutableStateOf<ExportReq?>(null) }
    var rename by remember { mutableStateOf<Waypoint?>(null) }
    var delete by remember { mutableStateOf<Waypoint?>(null) }
    ExportAndImport(export) { export = null }

    Column(Modifier.fillMaxSize().padding(14.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Puntos guardados", color = C.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("Importar", small = true) { doImport() }
                Btn("Exportar todo", small = true) { if (points.isEmpty()) AppState.toast("No hay datos para exportar") else export = ExportReq("points", points, emptyList(), "puntos") }
            }
        }
        if (points.isEmpty()) {
            Text("Aún no hay puntos.\nToca «Guardar punto» en el Panel para marcar tu ubicación actual.", color = C.mute, modifier = Modifier.padding(30.dp), lineHeight = 22.sp)
        } else LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(points, key = { it.id }) { p ->
                val key = "p${p.id}"; val on = key in shown
                Plate {
                    Text(p.name, color = C.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        String.format(Locale.US, "%.6f°, %.6f°", p.lat, p.lon) + "\n" + Geo.utmStr(p.lat, p.lon) + "\n" +
                                listOfNotNull(p.alt?.let { String.format(Locale.US, "Alt %.1f m", it) }, p.acc?.let { String.format(Locale.US, "±%.1f m", it) }).joinToString(" · ") + "\n" + fmtDate(p.t),
                        color = C.mute, fontFamily = Mono, fontSize = 13.sp, lineHeight = 20.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Btn(if (on) "Quitar del mapa" else "Ver en mapa", small = true) { if (on) AppState.hide(key) else AppState.show(key, true) }
                        Btn("Copiar", small = true) { clipboard.setText(AnnotatedString("${p.name}: ${String.format(Locale.US, "%.6f, %.6f", p.lat, p.lon)} | ${Geo.utmStr(p.lat, p.lon)}")); AppState.toast("Copiado") }
                        Btn("Exportar", small = true) { export = ExportReq("points", listOf(p), emptyList(), p.name) }
                        Btn("Renombrar", small = true) { rename = p }
                        Btn("Eliminar", small = true, kind = BtnKind.Danger) { delete = p }
                    }
                }
            }
        }
    }
    rename?.let { p -> PromptDialog("Nombre del punto", p.name) { n -> rename = null; if (n != null) AppState.renamePoint(p.id, n) } }
    delete?.let { p -> ConfirmDialog("¿Eliminar «${p.name}»?", "Eliminar") { ok -> delete = null; if (ok) AppState.deletePoint(p.id) } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoutesScreen() {
    val routes by AppState.routes.collectAsState()
    val shown by AppState.shown.collectAsState()
    val doImport = rememberImporter()
    var export by remember { mutableStateOf<ExportReq?>(null) }
    var rename by remember { mutableStateOf<Route?>(null) }
    var delete by remember { mutableStateOf<Route?>(null) }
    ExportAndImport(export) { export = null }

    Column(Modifier.fillMaxSize().padding(14.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Rutas guardadas", color = C.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("Importar", small = true) { doImport() }
                Btn("Exportar todo", small = true) { if (routes.isEmpty()) AppState.toast("No hay datos para exportar") else export = ExportReq("routes", emptyList(), routes, "rutas") }
            }
        }
        if (routes.isEmpty()) {
            Text("Aún no hay rutas.\nToca «Iniciar ruta» en el Panel, camina o conduce y luego «Finalizar ruta».", color = C.mute, modifier = Modifier.padding(30.dp), lineHeight = 22.sp)
        } else LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(routes, key = { it.id }) { r ->
                val key = "r${r.id}"; val on = key in shown
                val a = r.pts.first(); val b = r.pts.last()
                Plate {
                    if (r.polygon) Text("POLÍGONO", color = C.flag, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text(r.name, color = C.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (r.polygon)
                            "Área: ${Geo.fmtArea(Geo.areaM2(r.pts))}\nPerímetro: ${Geo.fmtDist(Geo.perimeter(r.pts, true))} · ${r.pts.size} vértices\nInicio: ${fmtDate(r.start)} · ${fmtDur(r.dur)}\nPrimer vértice UTM: ${Geo.utmStr(a.lat, a.lon)}"
                        else
                            "${Geo.fmtDist(r.dist)} · ${fmtDur(r.dur)} · ${r.pts.size} puntos\nInicio: ${fmtDate(r.start)}\nSalida UTM: ${Geo.utmStr(a.lat, a.lon)}\nLlegada UTM: ${Geo.utmStr(b.lat, b.lon)}",
                        color = C.mute, fontFamily = Mono, fontSize = 13.sp, lineHeight = 20.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Btn(if (on) "Quitar del mapa" else "Ver en mapa", small = true) { if (on) AppState.hide(key) else AppState.show(key, true) }
                        Btn("Exportar", small = true) { export = ExportReq("routes", emptyList(), listOf(r), r.name) }
                        if (r.pts.size >= 3) Btn(if (r.polygon) "Convertir a ruta" else "Convertir a polígono", small = true) { AppState.setPolygon(r.id, !r.polygon) }
                        Btn("Renombrar", small = true) { rename = r }
                        Btn("Eliminar", small = true, kind = BtnKind.Danger) { delete = r }
                    }
                }
            }
        }
    }
    rename?.let { r -> PromptDialog("Nombre de la ruta", r.name) { n -> rename = null; if (n != null) AppState.renameRoute(r.id, n) } }
    delete?.let { r -> ConfirmDialog("¿Eliminar «${r.name}»?", "Eliminar") { ok -> delete = null; if (ok) AppState.deleteRoute(r.id) } }
}

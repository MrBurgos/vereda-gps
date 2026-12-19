package com.vereda.gps

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun PanelScreen() {
    val fix by Gps.fix.collectAsState()
    val hasPerm by Gps.hasPermission.collectAsState()
    val gpsOn by Gps.gpsOn.collectAsState()
    val rec by Recorder.state.collectAsState()
    val tick by Recorder.tick.collectAsState()
    val heading by Compass.heading.collectAsState()
    val compassOk by Compass.available.collectAsState()
    val clipboard = LocalClipboardManager.current

    var dms by remember { mutableStateOf(false) }
    var askPointName by remember { mutableStateOf(false) }
    var askRoute by remember { mutableStateOf(false) }
    var askFinish by remember { mutableStateOf(false) }
    var askDiscardShort by remember { mutableStateOf(false) }
    var askCancel by remember { mutableStateOf(false) }

    val f = fix
    val utm = f?.let { Geo.toUtm(it.lat, it.lon) }
    val decl = f?.let { Declination.at(it.lat, it.lon) } ?: 0.0

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!hasPerm) WarnBox("Falta el permiso de ubicación. Actívalo en Ajustes > Apps > Vereda > Permisos.")
        else if (!gpsOn) WarnBox("El GPS está apagado. Actívalo en los ajustes del teléfono.")

        Plate(title = "Coordenadas geográficas", action = { SmallLink(if (dms) "Grados, min, seg" else "Grados decimales") { dms = !dms } }) {
            CoordRow("Latitud", if (f == null) "—" else if (dms) Geo.dms(f.lat, true) else String.format(Locale.US, "%.6f°", f.lat))
            Divider1()
            CoordRow("Longitud", if (f == null) "—" else if (dms) Geo.dms(f.lon, false) else String.format(Locale.US, "%.6f°", f.lon))
        }

        Plate(title = "UTM (WGS84)", action = {
            SmallLink("Copiar") {
                if (f == null || utm == null) AppState.toast("Aún no hay posición GPS")
                else { clipboard.setText(AnnotatedString(String.format(Locale.US, "%.6f, %.6f | %s", f.lat, f.lon, Geo.utmStr(f.lat, f.lon)))); AppState.toast("Copiado") }
            }
        }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Zona", color = C.mute, fontSize = 15.sp)
                Num(if (utm == null) "—" else "${utm.zone}${utm.band}", color = C.flag)
            }
            Divider1()
            CoordRow("Este", if (utm == null) "—" else String.format(Locale.US, "%.2f m", utm.easting))
            Divider1()
            CoordRow("Norte", if (utm == null) "—" else String.format(Locale.US, "%.2f m", utm.northing))
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Mini("Altitud", f?.alt?.let { String.format(Locale.US, "%.1f m", it) } ?: "N/D", Modifier.weight(1f))
            Mini("Precisión", f?.let { String.format(Locale.US, "±%.1f m", it.acc) } ?: "—", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Mini("Velocidad", f?.speed?.let { String.format(Locale.US, "%.1f km/h", it * 3.6) } ?: "N/D", Modifier.weight(1f))
            Mini("Rumbo GPS", f?.bearing?.let { "${Math.round(it)}°" } ?: "N/D", Modifier.weight(1f))
        }

        Plate(title = "Hacia dónde apuntas") {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Dial(heading, Modifier.size(128.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val h = heading
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Num(if (h == null) "—" else "${Math.round(h) % 360}°", 36)
                        Text(if (h == null) "" else Geo.card(h.toDouble()), color = C.flag, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        if (h == null) (if (compassOk) "Mueve el teléfono para activar la brújula" else "Este teléfono no tiene brújula")
                        else "Norte verdadero: ${Math.round(Geo.norm(h + decl))}°",
                        color = C.mute, fontSize = 12.sp
                    )
                    Text(if (f != null) String.format(Locale.US, "Declinación magnética: %.1f° %s", Math.abs(decl), if (decl < 0) "oeste" else "este") else "Declinación magnética: esperando GPS", color = C.mute, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "Acostado, indica hacia dónde apunta la parte superior del teléfono; vertical, hacia dónde apunta la cámara trasera. La lectura equivale a una brújula magnética. Si se ve errática, mueve el teléfono en forma de 8 para calibrarla.",
                color = C.mute, fontSize = 12.sp, lineHeight = 17.sp
            )
        }

        val r = rec
        if (r != null) {
            Plate(title = if (r.paused) "Ruta en pausa" else "Grabando ruta", accent = true) {
                Text(
                    when (r.mode) { "manual" -> "Puntos manuales"; "time" -> "Un punto cada ${fmtStep(r.step)} s"; else -> "Un punto cada ${fmtStep(r.step)} m" },
                    color = C.mute, fontSize = 13.sp
                )
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    RecStat(Geo.fmtDist(r.dist), "Distancia")
                    RecStat(fmtDur(Recorder.duration(r, maxOf(tick, System.currentTimeMillis()))), "Tiempo")
                    RecStat(r.pts.size.toString(), "Puntos")
                }
            }
        }

        // Botones
        if (r != null && r.mode == "manual") {
            Btn("Agregar punto a la ruta", Modifier.fillMaxWidth(), BtnKind.Primary) { AppState.toast(Recorder.manualAdd()) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Btn("Guardar punto", Modifier.weight(1f), BtnKind.Primary) { if (fix == null) AppState.toast("Aún no hay posición GPS") else askPointName = true }
            if (r == null) Btn("Iniciar ruta", Modifier.weight(1f)) { askRoute = true }
            else Btn(if (r.paused) "Reanudar" else "Pausar", Modifier.weight(1f)) { Recorder.togglePause() }
        }
        if (r != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Btn("Finalizar ruta", Modifier.weight(1f)) { if (r.pts.size < 2) askDiscardShort = true else askFinish = true }
                Btn("Cancelar ruta", Modifier.weight(1f), BtnKind.Danger) { askCancel = true }
            }
        }
        if (f != null) Text("Última actualización: " + SimpleDateFormat("dd/MM/yy HH:mm:ss", Locale.getDefault()).format(Date(f.time)), color = C.mute, fontSize = 13.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(8.dp))
    }

    if (askPointName) PromptDialog("Nombre del punto", "Punto ${AppState.points.value.size + 1}") { name ->
        askPointName = false
        val cur = Gps.fix.value
        if (name != null && cur != null) { AppState.addPoint(name, cur.lat, cur.lon, cur.alt, cur.acc.toDouble()); AppState.toast("Punto guardado") }
    }
    if (askRoute) RouteDialog { cfg ->
        askRoute = false
        if (cfg != null) {
            Recorder.start(VeredaApp.instance, cfg)
            AppState.toast(if (cfg.mode == "manual") "Ruta iniciada. Agrega los puntos con el botón" else "Ruta iniciada")
        }
    }
    if (askFinish) {
        val cur = rec
        FinishDialog(
            "Ruta " + SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(cur?.start ?: System.currentTimeMillis())),
            canPolygon = (cur?.pts?.size ?: 0) >= 3,
            areaText = if (cur != null && cur.pts.size >= 3) "Área: " + Geo.fmtArea(Geo.areaM2(cur.pts)) + " · Perímetro: " + Geo.fmtDist(Geo.perimeter(cur.pts, true)) else null
        ) { name, poly ->
            askFinish = false
            if (name != null && Recorder.finish(name, poly) != null) AppState.toast(if (poly) "Polígono guardado" else "Ruta guardada")
        }
    }
    if (askDiscardShort) ConfirmDialog("La ruta tiene muy pocos puntos. ¿Descartarla?", "Descartar") { ok -> askDiscardShort = false; if (ok) Recorder.cancel() }
    if (askCancel) ConfirmDialog("¿Cancelar la ruta en curso? Se descartarán sus ${rec?.pts?.size ?: 0} puntos.", "Cancelar ruta") { ok ->
        askCancel = false
        if (ok) { Recorder.cancel(); AppState.toast("Ruta cancelada") }
    }
}

private fun fmtStep(v: Double) = if (v == Math.floor(v)) v.toInt().toString() else v.toString()

fun fmtDur(ms: Long): String {
    val s = ms / 1000; val h = s / 3600; val m = s % 3600 / 60; val x = s % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, x) else String.format(Locale.US, "%d:%02d", m, x)
}

@Composable private fun Divider1() { Box(Modifier.fillMaxWidth().height(1.dp).background(C.line)) }

@Composable
private fun WarnBox(msg: String) {
    Box(Modifier.fillMaxWidth().border(BorderStroke(1.dp, C.bad), Shape6).padding(12.dp)) { Text(msg, color = C.text, fontSize = 15.sp) }
}

@Composable
private fun CoordRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = C.mute, fontSize = 15.sp)
        Num(value)
    }
}

@Composable
private fun Mini(label: String, value: String, modifier: Modifier) {
    Plate(modifier) {
        Text(label, color = C.mute, fontSize = 13.sp)
        Num(value, 20)
    }
}

@Composable
private fun RecStat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Num(value, 22)
        Text(label, color = C.mute, fontSize = 13.sp)
    }
}

/** Brújula: el disco gira para que el norte quede donde está el norte real. */
@Composable
fun Dial(heading: Float?, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val c = center
        val r = size.minDimension / 2 * 0.74f
        // marca fija arriba
        val tri = Path().apply {
            moveTo(c.x, c.y - size.minDimension / 2 + 2f)
            lineTo(c.x - 9f, c.y - size.minDimension / 2 + 22f)
            lineTo(c.x + 9f, c.y - size.minDimension / 2 + 22f)
            close()
        }
        drawPath(tri, C.flag)
        rotate(degrees = -(heading ?: 0f), pivot = c) {
            drawCircle(C.bg, r, c)
            drawCircle(C.line, r, c, style = Stroke(width = 3f))
            for (i in 0 until 24) {
                val a = Math.toRadians(i * 15.0)
                val len = if (i % 6 == 0) 0.17f else 0.09f
                val p1 = Offset(c.x + (r * sin(a)).toFloat(), c.y - (r * cos(a)).toFloat())
                val p2 = Offset(c.x + (r * (1 - len) * sin(a)).toFloat(), c.y - (r * (1 - len) * cos(a)).toFloat())
                drawLine(C.mute, p1, p2, strokeWidth = if (i % 6 == 0) 4f else 2f)
            }
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size.minDimension * 0.11f; textAlign = android.graphics.Paint.Align.CENTER; isFakeBoldText = true
            }
            fun letter(t: String, dx: Float, dy: Float, color: Int) {
                paint.color = color
                drawContext.canvas.nativeCanvas.drawText(t, c.x + dx * r * 0.62f, c.y + dy * r * 0.62f + paint.textSize * 0.35f, paint)
            }
            letter("N", 0f, -1f, C.flag.toArgb()); letter("E", 1f, 0f, C.text.toArgb())
            letter("S", 0f, 1f, C.text.toArgb()); letter("O", -1f, 0f, C.text.toArgb())
        }
    }
}

@Composable
fun FinishDialog(initial: String, canPolygon: Boolean, areaText: String?, onDone: (String?, Boolean) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    var poly by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { onDone(null, false) },
        containerColor = C.panel,
        title = { Text("Guardar ruta", color = C.text) },
        text = {
            Column {
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Nombre") }, modifier = Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth().padding(top = 10.dp).clickable(enabled = canPolygon) { poly = !poly }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = poly && canPolygon, onCheckedChange = { poly = it }, enabled = canPolygon)
                    Column {
                        Text("Guardar como polígono", color = if (canPolygon) C.text else C.mute, fontSize = 16.sp)
                        Text(if (canPolygon) "Une el último punto con el primero y calcula el área" else "Necesita al menos 3 puntos", color = C.mute, fontSize = 12.sp)
                    }
                }
                if (poly && canPolygon && areaText != null) Text(areaText, color = C.flag, fontFamily = Mono, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            }
        },
        confirmButton = { TextButton(onClick = { onDone(name.trim().ifEmpty { initial }, poly && canPolygon) }) { Text("Guardar", color = C.flag) } },
        dismissButton = { TextButton(onClick = { onDone(null, false) }) { Text("Cancelar", color = C.mute) } }
    )
}

@Composable
fun RouteDialog(onDone: (RecCfg?) -> Unit) {
    val saved = remember { Store.loadRcfg() }
    var mode by remember { mutableStateOf(saved.mode) }
    var timeTxt by remember { mutableStateOf(saved.time.toString()) }
    var distTxt by remember { mutableStateOf(saved.dist.toString()) }
    var valid by remember { mutableStateOf(saved.valid) }
    var err by remember { mutableStateOf("") }

    fun submit() {
        val t = timeTxt.replace(',', '.').toDoubleOrNull(); val d = distTxt.replace(',', '.').toDoubleOrNull()
        val v = if (mode == "time") t else d
        if (mode != "manual" && (v == null || v < 1)) { err = "Escribe un valor de 1 o más."; return }
        onDone(RecCfg(mode, Math.round(t ?: saved.time.toDouble()).toInt().coerceAtLeast(1), Math.round(d ?: saved.dist.toDouble()).toInt().coerceAtLeast(1), valid))
    }

    AlertDialog(
        onDismissRequest = { onDone(null) },
        containerColor = C.panel,
        title = { Text("Iniciar ruta", color = C.text) },
        text = {
            Column {
                Text("Elige cómo se agregarán los puntos a la ruta", color = C.mute, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                ModeRow("manual", "Agregar puntos manualmente", mode) { mode = it }
                ModeRow("time", "Automático, por tiempo", mode) { mode = it }
                ModeRow("dist", "Automático, por distancia", mode) { mode = it }
                if (mode != "manual") {
                    Row(Modifier.padding(start = 32.dp, top = 2.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Cada", color = C.text)
                        OutlinedTextField(
                            value = if (mode == "time") timeTxt else distTxt,
                            onValueChange = { if (mode == "time") timeTxt = it else distTxt = it },
                            singleLine = true, modifier = Modifier.width(96.dp),
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                        )
                        Text(if (mode == "time") "segundos" else "metros", color = C.text)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = valid, onCheckedChange = { valid = it })
                    Text("Solo con ubicación GPS válida (precisión de 50 m o mejor)", color = C.text, fontSize = 15.sp)
                }
                if (err.isNotEmpty()) Text(err, color = C.bad, fontSize = 14.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = { submit() }) { Text("Iniciar", color = C.flag) }
        },
        dismissButton = { TextButton(onClick = { onDone(null) }) { Text("Cancelar", color = C.mute) } }
    )
}

@Composable
private fun ModeRow(id: String, label: String, current: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().clickableNoRipple { onSelect(id) }, verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = current == id, onClick = { onSelect(id) })
        Text(label, color = C.text, fontSize = 16.sp)
    }
}

private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier = this.then(Modifier.clickable(onClick = onClick))

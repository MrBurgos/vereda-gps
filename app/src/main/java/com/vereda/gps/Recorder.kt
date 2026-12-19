package com.vereda.gps

import android.content.Context
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Cómo se agregan los puntos: "manual", "time" (cada N s) o "dist" (cada N m). */
data class RecCfg(val mode: String, val time: Int, val dist: Int, val valid: Boolean)

data class RecState(
    val start: Long, val mode: String, val step: Double, val valid: Boolean,
    val pts: List<Pt>, val dist: Double, val paused: Boolean,
    val pausedMs: Long, val pauseStart: Long, val lastAdd: Long
)

/** Grabación de rutas. Vive en el proceso de la app, no en la pantalla, para seguir con la pantalla apagada. */
object Recorder {
    val state = MutableStateFlow<RecState?>(null)
    /** Cambia cada segundo; sirve para refrescar el cronómetro. */
    val tick = MutableStateFlow(0L)
    private var started = false
    private const val MIN_ACC = 50f

    fun init() {
        if (started) return
        started = true
        state.value = Store.loadRec()
        VeredaApp.scope.launch { Gps.fix.collect { autoRec(true) } }
        VeredaApp.scope.launch {
            while (isActive) {
                delay(1000)
                autoRec(false)
                tick.value = System.currentTimeMillis()
            }
        }
    }

    fun duration(r: RecState, now: Long): Long =
        now - r.start - r.pausedMs - (if (r.paused) now - r.pauseStart else 0L)

    private fun validFix(r: RecState): Fix? {
        val f = Gps.fix.value ?: return null
        if (System.currentTimeMillis() - f.time > 30_000) return null
        if (r.valid && f.acc > MIN_ACC) return null
        return f
    }

    fun start(ctx: Context, cfg: RecCfg) {
        if (state.value != null) return
        Store.saveRcfg(cfg)
        state.value = RecState(
            System.currentTimeMillis(), cfg.mode, if (cfg.mode == "time") cfg.time.toDouble() else cfg.dist.toDouble(),
            cfg.valid, emptyList(), 0.0, false, 0L, 0L, 0L
        )
        Store.saveRec(state.value)
        TrackingService.start(ctx)
        autoRec(true)
    }

    private fun addPoint(r: RecState, f: Fix): RecState {
        val last = r.pts.lastOrNull()
        val d = if (last != null) Geo.haversine(last.lat, last.lon, f.lat, f.lon) else 0.0
        val n = r.copy(
            pts = r.pts + Pt(f.lat, f.lon, f.alt, f.acc.toDouble(), System.currentTimeMillis()),
            dist = r.dist + d, lastAdd = System.currentTimeMillis()
        )
        if (n.pts.size % 5 == 0 || n.pts.size == 1) Store.saveRec(n)
        return n
    }

    fun autoRec(fromGps: Boolean) {
        val r = state.value ?: return
        if (r.paused || r.mode == "manual") return
        val f = validFix(r) ?: return
        val last = r.pts.lastOrNull()
        val due = when (r.mode) {
            "time" -> last == null || System.currentTimeMillis() - r.lastAdd >= r.step * 1000
            else -> fromGps && (last == null || Geo.haversine(last.lat, last.lon, f.lat, f.lon) >= r.step)
        }
        if (due) state.value = addPoint(r, f)
    }

    /** Devuelve un mensaje para mostrar al usuario. */
    fun manualAdd(): String {
        val r = state.value ?: return ""
        if (r.paused) return "La ruta está en pausa"
        val f = validFix(r) ?: return if (Gps.fix.value == null) "Aún no hay posición GPS" else "La precisión del GPS es baja. Espera un momento"
        val n = addPoint(r, f)
        state.value = n
        return "Punto ${n.pts.size} agregado"
    }

    fun togglePause() {
        val r = state.value ?: return
        val now = System.currentTimeMillis()
        val n = if (r.paused) r.copy(paused = false, pausedMs = r.pausedMs + (now - r.pauseStart))
        else r.copy(paused = true, pauseStart = now)
        state.value = n
        Store.saveRec(n)
    }

    fun cancel() {
        state.value = null
        Store.saveRec(null)
    }

    /** Guarda la ruta. Devuelve null si tiene menos de 2 puntos (no se guarda). */
    fun finish(name: String, polygon: Boolean = false): Route? {
        var r = state.value ?: return null
        val now = System.currentTimeMillis()
        if (r.paused) r = r.copy(paused = false, pausedMs = r.pausedMs + (now - r.pauseStart))
        if (r.pts.size < 2) return null
        val route = Route(Formats.newId(), name, r.start, now, duration(r, now), r.dist, r.pts, polygon && r.pts.size >= 3)
        cancel()
        AppState.addRoute(route)
        return route
    }
}

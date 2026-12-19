package com.vereda.gps

import android.os.Handler
import android.os.Looper
import android.widget.Toast
import kotlinx.coroutines.flow.MutableStateFlow

/** Orden para mover el mapa (cada instancia es una orden distinta). */
sealed class MapCmd {
    class CenterOn(val lat: Double, val lon: Double, val minZoom: Double?) : MapCmd()
    class FitTo(val pts: List<LatLon>) : MapCmd()
}

/** Estado compartido de la app: puntos, rutas y qué se muestra en el mapa. */
object AppState {
    val points = MutableStateFlow<List<Waypoint>>(emptyList())
    val routes = MutableStateFlow<List<Route>>(emptyList())
    /** Claves "p123" (punto) y "r456" (ruta) visibles en el mapa. */
    val shown = MutableStateFlow<Set<String>>(emptySet())
    val layer = MutableStateFlow("osm")
    val search = MutableStateFlow<LatLon?>(null)
    val follow = MutableStateFlow(true)
    val tab = MutableStateFlow(0)
    val mapCmd = MutableStateFlow<MapCmd?>(null)

    fun init() {
        points.value = Store.loadPoints()
        routes.value = Store.loadRoutes()
        shown.value = Store.shown
        layer.value = Store.layer
    }

    private val main = Handler(Looper.getMainLooper())
    fun toast(msg: String) {
        main.post { Toast.makeText(VeredaApp.instance, msg, Toast.LENGTH_SHORT).show() }
    }

    fun setLayer(id: String) { layer.value = id; Store.layer = id }

    private fun setShown(s: Set<String>) { shown.value = s; Store.shown = s }

    fun addPoint(name: String, lat: Double, lon: Double, alt: Double?, acc: Double?): Long {
        val id = Formats.newId()
        points.value = listOf(Waypoint(id, name, lat, lon, alt, acc, System.currentTimeMillis())) + points.value
        Store.savePoints(points.value)
        setShown(shown.value + "p$id")
        return id
    }

    fun addRoute(r: Route) {
        routes.value = listOf(r) + routes.value
        Store.saveRoutes(routes.value)
        setShown(shown.value + "r${r.id}")
    }

    fun renamePoint(id: Long, name: String) {
        points.value = points.value.map { if (it.id == id) it.copy(name = name) else it }
        Store.savePoints(points.value)
    }

    fun renameRoute(id: Long, name: String) {
        routes.value = routes.value.map { if (it.id == id) it.copy(name = name) else it }
        Store.saveRoutes(routes.value)
    }

    /** Convierte una ruta en polígono (o al revés). Necesita al menos 3 puntos. */
    fun setPolygon(id: Long, polygon: Boolean) {
        routes.value = routes.value.map { if (it.id == id && it.pts.size >= 3) it.copy(polygon = polygon) else it }
        Store.saveRoutes(routes.value)
    }

    fun deletePoint(id: Long) {
        points.value = points.value.filter { it.id != id }
        Store.savePoints(points.value)
        setShown(shown.value - "p$id")
    }

    fun deleteRoute(id: Long) {
        routes.value = routes.value.filter { it.id != id }
        Store.saveRoutes(routes.value)
        setShown(shown.value - "r$id")
    }

    fun addImported(imp: Imported) {
        if (imp.points.isNotEmpty()) { points.value = imp.points + points.value; Store.savePoints(points.value) }
        if (imp.routes.isNotEmpty()) { routes.value = imp.routes + routes.value; Store.saveRoutes(routes.value) }
    }

    fun show(key: String, focus: Boolean) {
        setShown(shown.value + key)
        if (focus) focusOn(key)
    }

    fun hide(key: String) {
        if (key == "g") { search.value = null; return }
        setShown(shown.value - key)
    }

    fun hideAll() { search.value = null; setShown(emptySet()) }

    fun setSearch(lat: Double, lon: Double) {
        search.value = LatLon(lat, lon)
        follow.value = false
        mapCmd.value = MapCmd.CenterOn(lat, lon, 16.0)
    }

    /** Lleva el mapa al elemento (cambia a la pestaña del mapa y deja de seguirte). */
    fun focusOn(key: String) {
        val cmd: MapCmd = when {
            key == "g" -> search.value?.let { MapCmd.CenterOn(it.lat, it.lon, 16.0) } ?: return
            key.startsWith("p") -> points.value.firstOrNull { "p${it.id}" == key }?.let { MapCmd.CenterOn(it.lat, it.lon, 16.0) } ?: return
            else -> routes.value.firstOrNull { "r${it.id}" == key }?.let { r -> MapCmd.FitTo(r.pts.map { LatLon(it.lat, it.lon) }) } ?: return
        }
        follow.value = false
        tab.value = 1
        mapCmd.value = cmd
    }
}

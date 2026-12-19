package com.vereda.gps

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** Guarda puntos, rutas y ajustes en el almacenamiento privado de la app. */
object Store {
    private lateinit var dir: File
    private lateinit var prefs: SharedPreferences
    private val io = Executors.newSingleThreadExecutor()

    fun init(ctx: Context) {
        dir = File(ctx.filesDir, "data").apply { mkdirs() }
        prefs = ctx.getSharedPreferences("vereda", Context.MODE_PRIVATE)
    }

    private fun read(name: String): String? = try {
        val f = File(dir, name); if (f.exists()) f.readText() else null
    } catch (_: Exception) { null }

    private fun write(name: String, text: String?) {
        io.execute {
            try {
                val f = File(dir, name)
                if (text == null) { f.delete(); return@execute }
                val tmp = File(dir, "$name.tmp")
                tmp.writeText(text)
                if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
            } catch (_: Exception) { }
        }
    }

    private fun d(a: JSONArray, i: Int): Double? = if (a.isNull(i)) null else a.getDouble(i)
    private fun nz(v: Double?): Any = v ?: JSONObject.NULL

    private fun ptJson(p: Pt) = JSONArray().put(p.lat).put(p.lon).put(nz(p.alt)).put(nz(p.acc)).put(p.t)
    private fun ptFrom(a: JSONArray) = Pt(a.getDouble(0), a.getDouble(1), d(a, 2), d(a, 3), a.getLong(4))
    private fun ptsJson(l: List<Pt>) = JSONArray().also { arr -> l.forEach { arr.put(ptJson(it)) } }
    private fun ptsFrom(a: JSONArray) = (0 until a.length()).map { ptFrom(a.getJSONArray(it)) }

    /* Puntos */
    fun loadPoints(): List<Waypoint> = try {
        val a = JSONArray(read("points.json") ?: "[]")
        (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Waypoint(o.getLong("id"), o.getString("name"), o.getDouble("lat"), o.getDouble("lon"),
                if (o.isNull("alt")) null else o.getDouble("alt"), if (o.isNull("acc")) null else o.getDouble("acc"), o.getLong("t"))
        }
    } catch (_: Exception) { emptyList() }

    fun savePoints(l: List<Waypoint>) {
        val a = JSONArray()
        l.forEach { p ->
            a.put(JSONObject().put("id", p.id).put("name", p.name).put("lat", p.lat).put("lon", p.lon)
                .put("alt", nz(p.alt)).put("acc", nz(p.acc)).put("t", p.t))
        }
        write("points.json", a.toString())
    }

    /* Rutas */
    fun loadRoutes(): List<Route> = try {
        val a = JSONArray(read("routes.json") ?: "[]")
        (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Route(o.getLong("id"), o.getString("name"), o.getLong("start"), o.getLong("end"), o.getLong("dur"),
                o.getDouble("dist"), ptsFrom(o.getJSONArray("pts")), o.optBoolean("poly", false))
        }
    } catch (_: Exception) { emptyList() }

    fun saveRoutes(l: List<Route>) {
        val a = JSONArray()
        l.forEach { r ->
            a.put(JSONObject().put("id", r.id).put("name", r.name).put("start", r.start).put("end", r.end)
                .put("dur", r.dur).put("dist", r.dist).put("pts", ptsJson(r.pts)).put("poly", r.polygon))
        }
        write("routes.json", a.toString())
    }

    /* Ruta en grabación */
    fun loadRec(): RecState? = try {
        val t = read("rec.json")
        if (t == null) null else {
            val o = JSONObject(t)
            RecState(o.getLong("start"), o.getString("mode"), o.getDouble("step"), o.getBoolean("valid"),
                ptsFrom(o.getJSONArray("pts")), o.getDouble("dist"), o.getBoolean("paused"),
                o.getLong("pausedMs"), o.getLong("pauseStart"), o.getLong("lastAdd"))
        }
    } catch (_: Exception) { null }

    fun saveRec(r: RecState?) {
        if (r == null) { write("rec.json", null); return }
        write("rec.json", JSONObject().put("start", r.start).put("mode", r.mode).put("step", r.step).put("valid", r.valid)
            .put("pts", ptsJson(r.pts)).put("dist", r.dist).put("paused", r.paused).put("pausedMs", r.pausedMs)
            .put("pauseStart", r.pauseStart).put("lastAdd", r.lastAdd).toString())
    }

    /* Ajustes */
    var shown: Set<String>
        get() = prefs.getStringSet("shown", emptySet()) ?: emptySet()
        set(v) { prefs.edit().putStringSet("shown", HashSet(v)).apply() }

    var layer: String
        get() = prefs.getString("layer", "osm") ?: "osm"
        set(v) { prefs.edit().putString("layer", v).apply() }

    fun loadRcfg() = RecCfg(prefs.getString("rmode", "time") ?: "time", prefs.getInt("rtime", 20), prefs.getInt("rdist", 10), prefs.getBoolean("rvalid", true))
    fun saveRcfg(c: RecCfg) { prefs.edit().putString("rmode", c.mode).putInt("rtime", c.time).putInt("rdist", c.dist).putBoolean("rvalid", c.valid).apply() }
}

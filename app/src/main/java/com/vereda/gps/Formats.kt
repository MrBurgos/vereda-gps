package com.vereda.gps

import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory

enum class Format(val label: String, val desc: String, val ext: String, val mime: String) {
    KML("KML", "Google Earth, QGIS, Google My Maps", "kml", "application/vnd.google-earth.kml+xml"),
    KMZ("KMZ", "KML comprimido (Google Earth)", "kmz", "application/vnd.google-earth.kmz"),
    CSV("CSV", "Excel o Calc, con coordenadas UTM", "csv", "text/csv"),
    GPX("GPX", "Garmin y apps de senderismo", "gpx", "application/gpx+xml")
}

class ExportFile(val name: String, val mime: String, val bytes: ByteArray)

object Formats {
    private var seq = 0L
    fun newId(): Long = System.currentTimeMillis() * 100 + (seq++ % 100)

    private fun iso(t: Long): String {
        val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        f.timeZone = TimeZone.getTimeZone("UTC")
        return f.format(java.util.Date(t))
    }

    private val FRAC = Regex("""\.\d+""")
    private fun parseIso(s: String): Long? {
        val t = s.trim()
        if (t.isEmpty()) return null
        val clean = FRAC.replace(t, "")
        for (p in listOf("yyyy-MM-dd'T'HH:mm:ssX", "yyyy-MM-dd'T'HH:mm:ss")) {
            try {
                val f = SimpleDateFormat(p, Locale.US)
                if (!p.endsWith("X")) f.timeZone = TimeZone.getTimeZone("UTC")
                return f.parse(clean)?.time
            } catch (_: Exception) { }
        }
        return null
    }

    fun esc(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    fun safeName(s: String): String {
        val r = s.replace(Regex("[^\\p{L}\\p{N}_\\- ]+"), "").trim().replace(Regex("\\s+"), "_")
        return r.ifEmpty { "vereda" }
    }

    private fun num(v: Double, dec: Int) = String.format(Locale.US, "%.${dec}f", v)
    private fun z0(v: Double?) = v ?: 0.0

    /* ------------------------- EXPORTAR ------------------------- */

    fun kml(points: List<Waypoint>, routes: List<Route>, title: String): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<kml xmlns=\"http://www.opengis.net/kml/2.2\"><Document><name>")
            .append(esc(title)).append("</name>\n")
        for (p in points) {
            sb.append("<Placemark><name>").append(esc(p.name)).append("</name><description>")
                .append(esc(Geo.utmStr(p.lat, p.lon))).append("</description><TimeStamp><when>").append(iso(p.t))
                .append("</when></TimeStamp><Point><coordinates>").append(p.lon).append(',').append(p.lat).append(',')
                .append(z0(p.alt)).append("</coordinates></Point></Placemark>\n")
        }
        for (r in routes) {
            val poly = r.polygon && r.pts.size >= 3
            val desc = if (poly) "Área: " + Geo.fmtArea(Geo.areaM2(r.pts)) + " - Perímetro: " + Geo.fmtDist(Geo.perimeter(r.pts, true)) + " - " + r.pts.size + " vértices"
            else Geo.fmtDist(r.dist) + " - " + r.pts.size + " puntos"
            sb.append("<Placemark><name>").append(esc(r.name)).append("</name><description>")
                .append(esc(desc)).append("</description><TimeStamp><when>")
                .append(iso(r.start)).append("</when></TimeStamp><Style><LineStyle><color>ff8b4fff</color><width>4</width></LineStyle>")
            if (poly) sb.append("<PolyStyle><color>5f8b4fff</color></PolyStyle>")
            sb.append("</Style>")
            val ring = if (poly) r.pts + r.pts.first() else r.pts
            sb.append(if (poly) "<Polygon><tessellate>1</tessellate><outerBoundaryIs><LinearRing><coordinates>" else "<LineString><tessellate>1</tessellate><coordinates>")
            ring.forEachIndexed { i, p ->
                if (i > 0) sb.append(' ')
                sb.append(p.lon).append(',').append(p.lat).append(',').append(z0(p.alt))
            }
            sb.append(if (poly) "</coordinates></LinearRing></outerBoundaryIs></Polygon></Placemark>\n" else "</coordinates></LineString></Placemark>\n")
        }
        sb.append("</Document></kml>")
        return sb.toString()
    }

    private fun q(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
    private fun n1(v: Double?) = if (v != null) num(v, 1) else ""

    fun csv(points: List<Waypoint>, routes: List<Route>, kind: String): String {
        val rows = ArrayList<String>()
        fun utm(lat: Double, lon: Double): String {
            val u = Geo.toUtm(lat, lon)
            return q("${u.zone}${u.band}") + "," + num(u.easting, 2) + "," + num(u.northing, 2)
        }
        if (kind == "points") {
            rows.add("nombre,latitud,longitud,zona_utm,este_m,norte_m,altitud_m,precision_m,fecha_iso")
            for (p in points) rows.add(listOf(q(p.name), num(p.lat, 7), num(p.lon, 7), utm(p.lat, p.lon), n1(p.alt), n1(p.acc), iso(p.t)).joinToString(","))
        } else {
            rows.add("ruta,n,fecha_iso,latitud,longitud,zona_utm,este_m,norte_m,altitud_m,precision_m,poligono,area_m2,perimetro_m")
            for (r in routes) {
                val poly = r.polygon && r.pts.size >= 3
                val area = if (poly) num(Geo.areaM2(r.pts), 1) else ""
                val per = num(Geo.perimeter(r.pts, poly), 1)
                r.pts.forEachIndexed { i, p ->
                    rows.add(listOf(q(r.name), (i + 1).toString(), iso(p.t), num(p.lat, 7), num(p.lon, 7), utm(p.lat, p.lon), n1(p.alt), n1(p.acc), if (poly) "1" else "0", area, per).joinToString(","))
                }
            }
        }
        return "\uFEFF" + rows.joinToString("\r\n")
    }

    fun gpx(points: List<Waypoint>, routes: List<Route>): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"Vereda\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        for (p in points) {
            sb.append("<wpt lat=\"").append(p.lat).append("\" lon=\"").append(p.lon).append("\">")
            if (p.alt != null) sb.append("<ele>").append(num(p.alt, 1)).append("</ele>")
            sb.append("<time>").append(iso(p.t)).append("</time><name>").append(esc(p.name)).append("</name></wpt>\n")
        }
        for (r in routes) {
            sb.append("<trk><name>").append(esc(r.name)).append("</name><trkseg>\n")
            for (p in (if (r.polygon && r.pts.isNotEmpty()) r.pts + r.pts.first() else r.pts)) {
                sb.append("<trkpt lat=\"").append(p.lat).append("\" lon=\"").append(p.lon).append("\">")
                if (p.alt != null) sb.append("<ele>").append(num(p.alt, 1)).append("</ele>")
                sb.append("<time>").append(iso(p.t)).append("</time></trkpt>\n")
            }
            sb.append("</trkseg></trk>\n")
        }
        sb.append("</gpx>")
        return sb.toString()
    }

    /** kind: "points" o "routes". */
    fun build(fmt: Format, kind: String, points: List<Waypoint>, routes: List<Route>, base: String): ExportFile {
        val name = safeName(base)
        val pts = if (kind == "points") points else emptyList()
        val rts = if (kind == "routes") routes else emptyList()
        val bytes: ByteArray = when (fmt) {
            Format.KML -> kml(pts, rts, base).toByteArray(Charsets.UTF_8)
            Format.KMZ -> {
                val bo = ByteArrayOutputStream()
                ZipOutputStream(bo).use { z ->
                    z.putNextEntry(ZipEntry("doc.kml"))
                    z.write(kml(pts, rts, base).toByteArray(Charsets.UTF_8))
                    z.closeEntry()
                }
                bo.toByteArray()
            }
            Format.CSV -> csv(pts, rts, kind).toByteArray(Charsets.UTF_8)
            Format.GPX -> gpx(pts, rts).toByteArray(Charsets.UTF_8)
        }
        return ExportFile("$name.${fmt.ext}", fmt.mime, bytes)
    }

    /* ------------------------- IMPORTAR ------------------------- */

    private fun Element.tags(name: String): List<Element> {
        val l = getElementsByTagNameNS("*", name)
        return (0 until l.length).mapNotNull { l.item(it) as? Element }
    }
    private fun Element.text(name: String): String = tags(name).firstOrNull()?.textContent?.trim() ?: ""
    private fun okLL(lat: Double, lon: Double) = lat.isFinite() && lon.isFinite() && kotlin.math.abs(lat) <= 90 && kotlin.math.abs(lon) <= 180

    private fun parseCoords(s: String, t0: Long): List<Pt> =
        s.trim().split(Regex("\\s+")).mapNotNull { c ->
            val a = c.split(",").map { it.toDoubleOrNull() }
            val lon = a.getOrNull(0); val lat = a.getOrNull(1); val alt = a.getOrNull(2)
            if (lat == null || lon == null || !okLL(lat, lon)) null
            else Pt(lat, lon, if (alt != null && alt != 0.0) alt else null, null, t0)
        }

    private fun mkRoute(name: String, all: List<Pt>, polygon: Boolean = false): Route? {
        // En un polígono KML el último vértice repite al primero: se quita
        val pts = if (polygon && all.size > 1 && all.first().lat == all.last().lat && all.first().lon == all.last().lon) all.dropLast(1) else all
        if (pts.size < (if (polygon) 3 else 2)) return null
        var d = 0.0
        for (i in 1 until pts.size) d += Geo.haversine(pts[i - 1].lat, pts[i - 1].lon, pts[i].lat, pts[i].lon)
        val start = pts.first().t; val end = pts.last().t
        return Route(newId(), name, start, end, maxOf(0L, end - start), d, pts, polygon)
    }

    private fun parseKml(doc: Document, now: Long): Imported {
        val points = ArrayList<Waypoint>(); val routes = ArrayList<Route>()
        val root = doc.documentElement
        for (pm in root.tags("Placemark")) {
            val name = pm.text("name").ifEmpty { "Sin nombre" }
            val t0 = parseIso(pm.text("when")) ?: now
            for (pt in pm.tags("Point")) {
                val c = parseCoords(pt.text("coordinates"), t0).firstOrNull()
                if (c != null) points.add(Waypoint(newId(), name, c.lat, c.lon, c.alt, null, t0))
            }
            for (ls in pm.tags("LineString")) {
                mkRoute(name, parseCoords(ls.text("coordinates"), t0))?.let { routes.add(it) }
            }
            for (poly in pm.tags("Polygon")) {      // solo el contorno exterior; los huecos se ignoran
                val ring = poly.tags("outerBoundaryIs").firstOrNull()?.tags("LinearRing")?.firstOrNull() ?: continue
                mkRoute(name, parseCoords(ring.text("coordinates"), t0), polygon = true)?.let { routes.add(it) }
            }
            for (ring in pm.tags("LinearRing")) {   // anillos sueltos, fuera de un Polygon
                val parent = ring.parentNode?.localName
                if (parent == "outerBoundaryIs" || parent == "innerBoundaryIs") continue
                mkRoute(name, parseCoords(ring.text("coordinates"), t0))?.let { routes.add(it) }
            }
            for (tr in pm.tags("Track")) {
                val whens = tr.tags("when").map { parseIso(it.textContent) }
                val pts = tr.tags("coord").mapIndexedNotNull { k, e ->
                    val a = e.textContent.trim().split(Regex("\\s+")).map { it.toDoubleOrNull() }
                    val lon = a.getOrNull(0); val lat = a.getOrNull(1); val alt = a.getOrNull(2)
                    if (lat == null || lon == null || !okLL(lat, lon)) null
                    else Pt(lat, lon, if (alt != null && alt != 0.0) alt else null, null, whens.getOrNull(k) ?: t0)
                }
                mkRoute(name, pts)?.let { routes.add(it) }
            }
        }
        return Imported(points, routes)
    }

    private fun parseGpx(doc: Document, now: Long): Imported {
        val points = ArrayList<Waypoint>(); val routes = ArrayList<Route>()
        val root = doc.documentElement
        fun ll(el: Element): Pt? {
            val lat = el.getAttribute("lat").toDoubleOrNull(); val lon = el.getAttribute("lon").toDoubleOrNull()
            if (lat == null || lon == null || !okLL(lat, lon)) return null
            return Pt(lat, lon, el.text("ele").toDoubleOrNull(), null, parseIso(el.text("time")) ?: now)
        }
        for (w in root.tags("wpt")) ll(w)?.let { points.add(Waypoint(newId(), w.text("name").ifEmpty { "Sin nombre" }, it.lat, it.lon, it.alt, null, it.t)) }
        for (tk in root.tags("trk")) mkRoute(tk.text("name").ifEmpty { "Ruta importada" }, tk.tags("trkpt").mapNotNull { ll(it) })?.let { routes.add(it) }
        for (rt in root.tags("rte")) mkRoute(rt.text("name").ifEmpty { "Ruta importada" }, rt.tags("rtept").mapNotNull { ll(it) })?.let { routes.add(it) }
        return Imported(points, routes)
    }

    /** Lee KML, KMZ o GPX. Lanza IllegalArgumentException con un mensaje claro si no es válido. */
    fun import(fileName: String, bytes: ByteArray, now: Long = System.currentTimeMillis()): Imported {
        var data = bytes
        if (bytes.size > 3 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {   // zip (KMZ)
            var found: ByteArray? = null
            ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
                var e = z.nextEntry
                while (e != null) {
                    if (!e.isDirectory && e.name.lowercase().endsWith(".kml") && (found == null || e.name.lowercase() == "doc.kml")) found = z.readBytes()
                    e = z.nextEntry
                }
            }
            data = found ?: throw IllegalArgumentException("El KMZ no contiene un archivo KML")
        }
        val doc: Document = try {
            val f = DocumentBuilderFactory.newInstance()
            f.isNamespaceAware = true
            try { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) } catch (_: Exception) { }
            f.newDocumentBuilder().parse(ByteArrayInputStream(data))
        } catch (e: Exception) {
            throw IllegalArgumentException("Formato no compatible. Usa KML, KMZ o GPX")
        }
        return if (doc.documentElement.localName?.lowercase() == "gpx" || doc.documentElement.nodeName.lowercase() == "gpx")
            parseGpx(doc, now) else parseKml(doc, now)
    }
}

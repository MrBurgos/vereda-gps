package com.vereda.gps

import kotlin.math.*

data class Utm(val zone: Int, val band: Char, val easting: Double, val northing: Double)
data class LatLon(val lat: Double, val lon: Double)

/** Geodesia (WGS84) y utilidades de coordenadas. */
object Geo {
    private const val D2R = PI / 180.0
    private const val A = 6378137.0
    private const val F = 1 / 298.257223563
    private const val K0 = 0.9996
    private val E2 = F * (2 - F)
    private val EP2 = E2 / (1 - E2)

    fun toUtm(lat: Double, lon: Double): Utm {
        val zone = (floor((lon + 180) / 6).toInt() + 1).coerceIn(1, 60)
        val lon0 = (zone - 1) * 6 - 180 + 3.0
        val phi = lat * D2R
        val lam = (lon - lon0) * D2R
        val s = sin(phi); val c = cos(phi); val t = tan(phi)
        val n = A / sqrt(1 - E2 * s * s)
        val tt = t * t; val cc = EP2 * c * c; val aa = c * lam
        val m = A * ((1 - E2 / 4 - 3 * E2 * E2 / 64 - 5 * E2.pow(3) / 256) * phi -
                (3 * E2 / 8 + 3 * E2 * E2 / 32 + 45 * E2.pow(3) / 1024) * sin(2 * phi) +
                (15 * E2 * E2 / 256 + 45 * E2.pow(3) / 1024) * sin(4 * phi) -
                (35 * E2.pow(3) / 3072) * sin(6 * phi))
        val e = K0 * n * (aa + (1 - tt + cc) * aa.pow(3) / 6 +
                (5 - 18 * tt + tt * tt + 72 * cc - 58 * EP2) * aa.pow(5) / 120) + 500000
        var nn = K0 * (m + n * t * (aa * aa / 2 + (5 - tt + 9 * cc + 4 * cc * cc) * aa.pow(4) / 24 +
                (61 - 58 * tt + tt * tt + 600 * cc - 330 * EP2) * aa.pow(6) / 720))
        if (lat < 0) nn += 1e7
        val bands = "CDEFGHJKLMNPQRSTUVWX"
        val band = if (lat < -80) 'C' else if (lat >= 84) 'X' else bands[min(19, floor((lat + 80) / 8).toInt())]
        return Utm(zone, band, e, nn)
    }

    fun fromUtm(zone: Int, north: Boolean, e: Double, n: Double): LatLon {
        val e1 = (1 - sqrt(1 - E2)) / (1 + sqrt(1 - E2))
        val x = e - 500000
        val y = if (north) n else n - 1e7
        val m = y / K0
        val mu = m / (A * (1 - E2 / 4 - 3 * E2 * E2 / 64 - 5 * E2.pow(3) / 256))
        val phi1 = mu + (3 * e1 / 2 - 27 * e1.pow(3) / 32) * sin(2 * mu) +
                (21 * e1 * e1 / 16 - 55 * e1.pow(4) / 32) * sin(4 * mu) +
                (151 * e1.pow(3) / 96) * sin(6 * mu) + (1097 * e1.pow(4) / 512) * sin(8 * mu)
        val s = sin(phi1); val c = cos(phi1); val t = tan(phi1)
        val n1 = A / sqrt(1 - E2 * s * s)
        val t1 = t * t; val c1 = EP2 * c * c
        val r1 = A * (1 - E2) / (1 - E2 * s * s).pow(1.5)
        val d = x / (n1 * K0)
        val lat = phi1 - (n1 * t / r1) * (d * d / 2 - (5 + 3 * t1 + 10 * c1 - 4 * c1 * c1 - 9 * EP2) * d.pow(4) / 24 +
                (61 + 90 * t1 + 298 * c1 + 45 * t1 * t1 - 252 * EP2 - 3 * c1 * c1) * d.pow(6) / 720)
        val lon0 = (zone - 1) * 6 - 180 + 3.0
        val lon = lon0 + ((d - (1 + 2 * t1 + c1) * d.pow(3) / 6 +
                (5 - 2 * c1 + 28 * t1 - 3 * c1 * c1 + 8 * EP2 + 24 * t1 * t1) * d.pow(5) / 120) / c) / D2R
        return LatLon(lat / D2R, lon)
    }

    fun haversine(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
        val r = 6371008.8
        val dLat = (bLat - aLat) * D2R
        val dLon = (bLon - aLon) * D2R
        val x = sin(dLat / 2).pow(2) + cos(aLat * D2R) * cos(bLat * D2R) * sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(x))
    }

    fun norm(d: Double): Double = ((d % 360) + 360) % 360

    /** Rumbo verdadero (0-360) de A hacia B. */
    fun bearing(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
        val p1 = aLat * D2R; val p2 = bLat * D2R; val dl = (bLon - aLon) * D2R
        return norm(atan2(sin(dl) * cos(p2), cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)) / D2R)
    }

    private val CARD = arrayOf("N", "NE", "E", "SE", "S", "SO", "O", "NO")
    fun card(d: Double): String = CARD[(norm(d) / 45).roundToInt() % 8]

    fun dms(v: Double, isLat: Boolean): String {
        val hem = if (isLat) (if (v >= 0) "N" else "S") else (if (v >= 0) "E" else "O")
        val a = abs(v)
        var d = floor(a).toInt(); var m = floor((a - d) * 60).toInt(); var s = ((a - d) * 60 - m) * 60
        if (s >= 59.995) { s = 0.0; m++ }
        if (m >= 60) { m = 0; d++ }
        return String.format(java.util.Locale.US, "%d° %02d′ %05.2f″ %s", d, m, s, hem)
    }

    private val NUM = Regex("""\d+(?:\.\d+)?""")
    /** Acepta grados decimales (19.9027) o grados, minutos y segundos (19°54'09.8"N). NaN si no es válido. */
    fun parseCoord(str: String): Double {
        val t = str.trim().uppercase().replace(',', '.')
        val nums = NUM.findAll(t).map { it.value.toDouble() }.toList()
        if (nums.isEmpty()) return Double.NaN
        var v = 0.0
        nums.take(3).forEachIndexed { i, n -> v += n / 60.0.pow(i) }
        val letters = t.filter { it in 'A'..'Z' }
        if (t.startsWith("-") || 'S' in letters || 'W' in letters || 'O' in letters) v = -v
        return v
    }

    data class Near(val dist: Double, val lat: Double, val lon: Double)

    /** Punto de la ruta más cercano a (lat, lon). */
    fun nearestOnRoute(lat: Double, lon: Double, pts: List<Pt>): Near? {
        if (pts.isEmpty()) return null
        val kx = cos(lat * D2R) * 111320; val ky = 110540.0
        var best: Near? = null
        for (i in pts.indices) {
            val a = pts[i]; val b = pts.getOrElse(i + 1) { a }
            val ax = (a.lon - lon) * kx; val ay = (a.lat - lat) * ky
            val bx = (b.lon - lon) * kx; val by = (b.lat - lat) * ky
            val dx = bx - ax; val dy = by - ay; val l2 = dx * dx + dy * dy
            val t = if (l2 > 0) max(0.0, min(1.0, -(ax * dx + ay * dy) / l2)) else 0.0
            val cx = ax + t * dx; val cy = ay + t * dy; val d = hypot(cx, cy)
            if (best == null || d < best.dist) best = Near(d, lat + cy / ky, lon + cx / kx)
        }
        return best
    }

    private fun mPerDegLat(lat: Double) = 111132.92 - 559.82 * cos(2 * lat * D2R) + 1.175 * cos(4 * lat * D2R)
    private fun mPerDegLon(lat: Double) = 111412.84 * cos(lat * D2R) - 93.5 * cos(3 * lat * D2R)

    /** Área en m² de un polígono (se cierra solo), con proyección local sobre el elipsoide WGS84. */
    fun areaM2(pts: List<Pt>): Double {
        if (pts.size < 3) return 0.0
        val lat0 = pts.sumOf { it.lat } / pts.size
        val lon0 = pts[0].lon
        val kx = mPerDegLon(lat0); val ky = mPerDegLat(lat0)
        var s = 0.0
        for (i in pts.indices) {
            val a = pts[i]; val b = pts[(i + 1) % pts.size]
            s += ((a.lon - lon0) * kx) * ((b.lat - lat0) * ky) - ((b.lon - lon0) * kx) * ((a.lat - lat0) * ky)
        }
        return abs(s) / 2
    }

    /** Longitud en metros; con closed=true suma el tramo que une el último punto con el primero. */
    fun perimeter(pts: List<Pt>, closed: Boolean): Double {
        var d = 0.0
        for (i in 1 until pts.size) d += haversine(pts[i - 1].lat, pts[i - 1].lon, pts[i].lat, pts[i].lon)
        if (closed && pts.size > 2) d += haversine(pts.last().lat, pts.last().lon, pts.first().lat, pts.first().lon)
        return d
    }

    /** ¿El punto está dentro del polígono? */
    fun contains(pts: List<Pt>, lat: Double, lon: Double): Boolean {
        var inside = false
        var j = pts.size - 1
        for (i in pts.indices) {
            val a = pts[i]; val b = pts[j]
            if ((a.lat > lat) != (b.lat > lat) && lon < (b.lon - a.lon) * (lat - a.lat) / (b.lat - a.lat) + a.lon) inside = !inside
            j = i
        }
        return inside
    }

    fun fmtArea(m2: Double): String =
        if (m2 >= 10_000) String.format(java.util.Locale.US, "%.2f ha (%.0f m²)", m2 / 10_000, m2)
        else String.format(java.util.Locale.US, "%.0f m²", m2)

    fun fmtDist(m: Double): String =
        if (m >= 1000) String.format(java.util.Locale.US, "%.2f km", m / 1000) else "${m.roundToInt()} m"

    fun utmStr(lat: Double, lon: Double): String {
        val u = toUtm(lat, lon)
        return String.format(java.util.Locale.US, "%d%s %.2f E %.2f N", u.zone, u.band, u.easting, u.northing)
    }
}

/** Declinación magnética (modelo WMM2025, época 2027.0), malla de 5° en décimas de grado. */
object Declination {
    private var data: IntArray = IntArray(0)
    fun load(text: String) { data = text.split(',').map { it.trim().toInt() }.toIntArray() }
    /** Grados; este positivo. */
    fun at(lat: Double, lon: Double): Double {
        if (data.size < 2409) return 0.0
        val la = lat.coerceIn(-80.0, 80.0)
        val y = (la + 80) / 5
        val x = (((lon + 180) % 360) + 360) % 360 / 5
        val y0 = min(floor(y).toInt(), 31); val x0 = floor(x).toInt()
        val fy = y - y0; val fx = x - x0
        fun g(j: Int, i: Int) = data[j * 73 + i] / 10.0
        return (g(y0, x0) * (1 - fx) + g(y0, x0 + 1) * fx) * (1 - fy) +
                (g(y0 + 1, x0) * (1 - fx) + g(y0 + 1, x0 + 1) * fx) * fy
    }
}

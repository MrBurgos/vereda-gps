package com.vereda.gps

/** Punto de una ruta. */
data class Pt(val lat: Double, val lon: Double, val alt: Double?, val acc: Double?, val t: Long)

/** Punto guardado. */
data class Waypoint(
    val id: Long, val name: String, val lat: Double, val lon: Double,
    val alt: Double?, val acc: Double?, val t: Long
)

data class Route(
    val id: Long, val name: String, val start: Long, val end: Long,
    val dur: Long, val dist: Double, val pts: List<Pt>,
    /** Si es true, el último punto se une con el primero y la ruta encierra un área. */
    val polygon: Boolean = false
)

class Imported(val points: List<Waypoint>, val routes: List<Route>)

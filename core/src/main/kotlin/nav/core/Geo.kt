package nav.core

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

data class LatLon(val lat: Double, val lon: Double)

object Geo {
    private const val R = 6_371_008.8

    private fun rad(d: Double) = d * PI / 180.0

    /** Great-circle distance in meters. */
    fun dist(a: LatLon, b: LatLon): Double {
        val dLat = rad(b.lat - a.lat)
        val dLon = rad(b.lon - a.lon)
        val h = sin(dLat / 2).let { it * it } +
            cos(rad(a.lat)) * cos(rad(b.lat)) * sin(dLon / 2).let { it * it }
        return 2 * R * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /** Initial bearing in degrees, 0 = north, clockwise. */
    fun bearing(a: LatLon, b: LatLon): Double {
        val y = sin(rad(b.lon - a.lon)) * cos(rad(b.lat))
        val x = cos(rad(a.lat)) * sin(rad(b.lat)) -
            sin(rad(a.lat)) * cos(rad(b.lat)) * cos(rad(b.lon - a.lon))
        return (atan2(y, x) * 180 / PI + 360) % 360
    }

    fun lerp(a: LatLon, b: LatLon, t: Double) =
        LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)

    /** Shortest signed difference b - a in degrees, in (-180, 180]. */
    fun angleDiff(a: Double, b: Double): Double {
        var d = (b - a) % 360
        if (d > 180) d -= 360
        if (d <= -180) d += 360
        return d
    }
}

/** A polyline with cumulative distances, for positions measured in meters along it. */
class Polyline(val pts: List<LatLon>) {
    val cum: DoubleArray = DoubleArray(pts.size).also {
        for (i in 1 until pts.size) it[i] = it[i - 1] + Geo.dist(pts[i - 1], pts[i])
    }
    val length: Double get() = if (cum.isEmpty()) 0.0 else cum.last()

    /** Index i of the segment pts[i]..pts[i+1] that contains distance d. */
    fun indexAt(d: Double): Int {
        if (pts.size < 2) return 0
        var lo = 0
        var hi = pts.size - 2
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (cum[mid] <= d) lo = mid else hi = mid - 1
        }
        return lo
    }

    fun pointAt(d: Double): LatLon {
        if (pts.size < 2) return pts.firstOrNull() ?: LatLon(0.0, 0.0)
        val dd = d.coerceIn(0.0, length)
        val i = indexAt(dd)
        val seg = cum[i + 1] - cum[i]
        val t = if (seg <= 0) 0.0 else (dd - cum[i]) / seg
        return Geo.lerp(pts[i], pts[i + 1], t)
    }

    /** Bearing of the line at d, smoothed over the next [ahead] meters. */
    fun bearingAt(d: Double, ahead: Double = 15.0): Double {
        if (pts.size < 2) return 0.0
        val a = pointAt(d)
        val b = pointAt(minOf(length, d + ahead))
        if (Geo.dist(a, b) < 0.5) {
            val i = indexAt(d)
            return Geo.bearing(pts[i], pts[i + 1])
        }
        return Geo.bearing(a, b)
    }

    fun slice(d0: Double, d1: Double): List<LatLon> {
        if (pts.size < 2) return pts
        val a = d0.coerceIn(0.0, length)
        val b = d1.coerceIn(a, length)
        val out = ArrayList<LatLon>()
        out.add(pointAt(a))
        var i = indexAt(a) + 1
        while (i < pts.size && cum[i] < b) { out.add(pts[i]); i++ }
        out.add(pointAt(b))
        return out
    }

    data class Projection(val d: Double, val offset: Double, val point: LatLon)

    /**
     * Nearest point on the line to [p], searching distances in [from, to].
     * Uses a local flat projection, accurate to well under a meter at city scale.
     */
    fun project(p: LatLon, from: Double = 0.0, to: Double = length): Projection {
        if (pts.size < 2) return Projection(0.0, pts.firstOrNull()?.let { Geo.dist(it, p) } ?: 0.0, pts.firstOrNull() ?: p)
        val kx = 111_320.0 * cos(p.lat * PI / 180)
        val ky = 110_540.0
        var best = Projection(0.0, Double.MAX_VALUE, pts[0])
        val i0 = indexAt(from.coerceIn(0.0, length))
        val i1 = indexAt(to.coerceIn(0.0, length))
        for (i in i0..i1) {
            val a = pts[i]
            val b = pts[i + 1]
            val ax = (a.lon - p.lon) * kx
            val ay = (a.lat - p.lat) * ky
            val bx = (b.lon - p.lon) * kx
            val by = (b.lat - p.lat) * ky
            val dx = bx - ax
            val dy = by - ay
            val l2 = dx * dx + dy * dy
            val t = if (l2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / l2).coerceIn(0.0, 1.0)
            val off = hypot(ax + dx * t, ay + dy * t)
            if (off < best.offset) {
                best = Projection(cum[i] + (cum[i + 1] - cum[i]) * t, off, Geo.lerp(a, b, t))
            }
        }
        return best
    }
}

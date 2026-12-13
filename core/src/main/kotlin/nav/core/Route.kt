package nav.core

/** Traffic level, as in the mockup legend: свободно / плотно / пробка. */
enum class Flow { FREE, DENSE, JAM;
    companion object {
        /** Mockup thresholds for a measured speed in km/h. */
        fun ofSpeed(kmh: Double) = when {
            kmh < 18 -> JAM
            kmh < 35 -> DENSE
            else -> FREE
        }
    }
}

/** A stretch of the route with its expected (traffic flow) speed. */
data class Seg(val from: Double, val to: Double, val speedKmh: Double, val flow: Flow) {
    val length get() = to - from
}

data class SpeedLimit(val from: Double, val to: Double, val kmh: Double)

enum class Turn { DEPART, STRAIGHT, LEFT, RIGHT, SLIGHT_LEFT, SLIGHT_RIGHT, SHARP_LEFT, SHARP_RIGHT, UTURN, ROUNDABOUT, ARRIVE;
    val isLeft get() = this == LEFT || this == SLIGHT_LEFT || this == SHARP_LEFT || this == UTURN
    val isRight get() = this == RIGHT || this == SLIGHT_RIGHT || this == SHARP_RIGHT
    /** Comfortable speed to take this maneuver at, km/h. */
    val cornerKmh get() = when (this) {
        SLIGHT_LEFT, SLIGHT_RIGHT -> 45.0
        LEFT, RIGHT, ROUNDABOUT -> 22.0
        SHARP_LEFT, SHARP_RIGHT -> 16.0
        UTURN -> 10.0
        ARRIVE -> 0.0
        else -> Double.MAX_VALUE
    }
}

data class Maneuver(val at: Double, val turn: Turn, val street: String, val text: String)

data class StreetSpan(val from: Double, val name: String)

class Route(
    val line: Polyline,
    val segs: List<Seg>,
    val maneuvers: List<Maneuver>,
    val streets: List<StreetSpan>,
    val limits: List<SpeedLimit>,
    /** Provider's travel time with live traffic. */
    val travelSec: Double,
    /** Provider's travel time on empty roads. */
    val noTrafficSec: Double,
    val viaName: String,
    /** Provider of the geometry: "tomtom", "here", "mapbox", or "demo" for the offline fallback. */
    val source: String,
    /** Every provider whose traffic went into [segs]. */
    val sources: List<String> = listOf(source),
) {
    val length get() = line.length
    val delaySec get() = (travelSec - noTrafficSec).coerceAtLeast(0.0)

    fun segIndexAt(d: Double): Int {
        val i = segs.indexOfFirst { d < it.to }
        return if (i < 0) segs.lastIndex else i
    }

    fun streetAt(d: Double): String =
        streets.lastOrNull { it.from <= d + 1 }?.name?.takeIf { it.isNotBlank() } ?: ""

    /** Next maneuver strictly ahead of d (the arrival at the end if none). */
    fun nextManeuver(d: Double): Maneuver =
        maneuvers.firstOrNull { it.at > d + 2 && it.turn != Turn.DEPART }
            ?: Maneuver(length, Turn.ARRIVE, "", "Прибытие")

    fun limitAt(d: Double): Double? = limits.firstOrNull { d >= it.from && d < it.to }?.kmh

    /** Copy of this route with a jam forced on [from, to), used by "Пробка впереди" in the simulator. */
    fun withJam(from: Double, to: Double, kmh: Double = 8.0): Route {
        val out = ArrayList<Seg>()
        for (s in segs) {
            if (s.to <= from || s.from >= to) { out.add(s); continue }
            if (s.from < from) out.add(s.copy(to = from))
            out.add(Seg(maxOf(s.from, from), minOf(s.to, to), kmh, Flow.JAM))
            if (s.to > to) out.add(s.copy(from = to))
        }
        return Route(line, out, maneuvers, streets, limits, travelSec, noTrafficSec, viaName, source, sources)
    }

    /** First jam (or dense traffic) stretch that starts ahead of d. */
    fun jamAhead(d: Double): Seg? = segs.firstOrNull { it.to > d && it.flow == Flow.JAM }
        ?: segs.firstOrNull { it.to > d && it.flow == Flow.DENSE }
}

object Eta {
    /**
     * Seconds left from position [s] at current speed [vKmh].
     * Like the mockup: on the current stretch we blend the car's own speed (60%) with the
     * traffic flow speed (40%); everything after it uses the traffic flow speed.
     */
    fun remainingSec(route: Route, s: Double, vKmh: Double): Double {
        var t = 0.0
        val cur = route.segIndexAt(s)
        for (i in cur until route.segs.size) {
            val sg = route.segs[i]
            val len = sg.to - maxOf(s, sg.from)
            if (len <= 0) continue
            var sp = sg.speedKmh
            if (i == cur && vKmh > 1) sp = 0.6 * vKmh + 0.4 * sg.speedKmh
            t += len / 1000.0 / sp.coerceAtLeast(3.0) * 3600
        }
        return t
    }
}

/**
 * Turns provider data into contiguous traffic segments.
 * [intervals] are stretches with the provider's travel time (between maneuvers, say);
 * [overlays] are traffic incidents with their own speed or delay.
 */
object SegBuilder {
    data class Interval(val from: Double, val to: Double, val sec: Double)
    data class Overlay(val from: Double, val to: Double, val speedKmh: Double?, val delaySec: Double, val flow: Flow)

    fun build(length: Double, intervals: List<Interval>, overlays: List<Overlay>): List<Seg> {
        if (length <= 0) return emptyList()
        val ivs = intervals.filter { it.to > it.from }.ifEmpty { listOf(Interval(0.0, length, length / (40 / 3.6))) }
        val ovs = overlays.filter { it.to > it.from }
        // Base speed of each interval when its incident stretches are taken out.
        fun clamp(v: Double) = v.coerceIn(5.0, 130.0)
        val rawBase = ivs.map { clamp((it.to - it.from) / it.sec.coerceAtLeast(1.0) * 3.6) }
        fun baseAt(d: Double): Double {
            val k = ivs.indexOfFirst { d < it.to }.let { if (it < 0) ivs.lastIndex else it }
            return rawBase[k]
        }
        fun ovSpeed(o: Overlay): Double = o.speedKmh?.takeIf { it > 0 } ?: run {
            val len = o.to - o.from
            val free = len / (baseAt((o.from + o.to) / 2) / 3.6)
            clamp(len / (free + o.delaySec) * 3.6)
        }
        val base = ivs.mapIndexed { k, iv ->
            var len = iv.to - iv.from
            var time = iv.sec
            for (o in ovs) {
                val a = maxOf(o.from, iv.from)
                val b = minOf(o.to, iv.to)
                if (b > a) { len -= b - a; time -= (b - a) / (ovSpeed(o) / 3.6) }
            }
            if (len > 1 && time > 1) clamp(len / time * 3.6) else rawBase[k]
        }
        val cuts = sortedSetOf(0.0, length)
        ivs.forEach { cuts.add(it.from.coerceIn(0.0, length)); cuts.add(it.to.coerceIn(0.0, length)) }
        ovs.forEach { cuts.add(it.from.coerceIn(0.0, length)); cuts.add(it.to.coerceIn(0.0, length)) }
        val pts = cuts.toList()
        val out = ArrayList<Seg>()
        for (j in 0 until pts.size - 1) {
            val a = pts[j]
            val b = pts[j + 1]
            if (b - a < 0.01) continue
            val mid = (a + b) / 2
            val ov = ovs.firstOrNull { mid >= it.from && mid < it.to }
            val seg = if (ov != null) Seg(a, b, ovSpeed(ov), ov.flow)
            else {
                val k = ivs.indexOfFirst { mid < it.to }.let { if (it < 0) ivs.lastIndex else it }
                Seg(a, b, base[k], Flow.FREE)
            }
            val last = out.lastOrNull()
            if (last != null && last.flow == seg.flow && kotlin.math.abs(last.speedKmh - seg.speedKmh) < 0.5) {
                out[out.lastIndex] = last.copy(to = b)
            } else out.add(seg)
        }
        return out
    }
}

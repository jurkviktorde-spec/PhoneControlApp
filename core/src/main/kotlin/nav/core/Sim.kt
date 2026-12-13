package nav.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Drives a virtual car along a route in real time.
 * It keeps to the speed limit, follows the live traffic speed on each stretch
 * (stop-and-go in jams), and brakes smoothly before turns, slower limits, jams and the finish.
 */
class Simulator(private val defaultLimits: DefaultLimits = DefaultLimits.EU) {
    var s = 0.0; private set          // meters along the route
    var v = 0.0; private set          // m/s
    var t = 0.0; private set          // seconds since start
    var limitKmh: Double? = null; private set
    /** Why the car drives the way it does right now (the "Симуляция" card of the mockup). */
    var why = "Разгоняемся"; private set
    var whySub = ""; private set
    private var capWhy = ""
    private var capSub = ""

    data class DefaultLimits(val urban: Double, val rural: Double) {
        companion object {
            val EU = DefaultLimits(50.0, 100.0)
            val RU = DefaultLimits(60.0, 90.0)
        }
    }

    fun reset(s0: Double = 0.0) { s = s0; v = 0.0; t = 0.0 }

    /** Continue on a new route (after a traffic refresh) from its start, keeping speed. */
    fun rebase() { s = 0.0 }

    val vKmh get() = v * 3.6

    /** Legal limit at d, or a guess from the road's own speed when the provider gave none. */
    fun limitAt(route: Route, d: Double): Double {
        route.limitAt(d)?.let { return it }
        val seg = route.segs.getOrNull(route.segIndexAt(d)) ?: return defaultLimits.urban
        val guess = if (seg.flow == Flow.FREE) seg.speedKmh * 1.2 else defaultLimits.urban
        return when {
            guess > 95 -> 130.0
            guess > 62 -> defaultLimits.rural
            else -> defaultLimits.urban
        }
    }

    /** Speed the driver wants on the stretch at d, ignoring what lies ahead. km/h. */
    fun cruiseAt(route: Route, d: Double, time: Double): Double {
        val lim = limitAt(route, d)
        val i = route.segIndexAt(d)
        val seg = route.segs.getOrNull(i) ?: return lim
        val jitter = 0.95 + 0.05 * sin(i * 1.7 + time / 23.0)
        return when (seg.flow) {
            Flow.FREE -> lim * jitter
            Flow.DENSE -> minOf(lim, seg.speedKmh * (0.9 + 0.25 * sin(2 * PI * time / 55.0)))
            // Stop-and-go around the jam's average speed.
            Flow.JAM -> minOf(lim, (seg.speedKmh * (1 + 0.95 * sin(2 * PI * time / 40.0))).coerceAtLeast(0.0))
        }
    }

    /** Highest speed (m/s) at s that still lets us brake to every constraint ahead. */
    private fun brakingCap(route: Route, time: Double): Double {
        val brake = 2.0 // m/s², comfortable
        var cap = Double.MAX_VALUE
        fun need(dist: Double, kmh: Double, why: String, sub: String) {
            if (dist < 0) return
            val vc = kmh / 3.6
            val c = sqrt(vc * vc + 2 * brake * dist)
            if (c < cap) { cap = c; capWhy = why; capSub = sub }
        }
        fun m(d: Double) = "через ${Texts.dist(d)}"
        val horizon = 400.0
        for (m in route.maneuvers) {
            if (m.at <= s + 1 || m.turn == Turn.DEPART) continue
            if (m.at > s + horizon) break
            need(m.at - s, m.turn.cornerKmh, "Тормозим перед манёвром", "${m(m.at - s)}, в повороте до ${m.turn.cornerKmh.toInt()} км/ч")
        }
        need(route.length - s, 0.0, "Подъезжаем к месту", "осталось ${Texts.dist(route.length - s)}")
        for (l in route.limits) if (l.from > s && l.from < s + horizon) need(l.from - s, l.kmh, "Снижаем до ${l.kmh.toInt()} км/ч", "знак ограничения ${m(l.from - s)}")
        for (sg in route.segs) if (sg.from > s && sg.from < s + horizon && sg.flow != Flow.FREE)
            need(sg.from - s, sg.speedKmh, if (sg.flow == Flow.JAM) "Впереди пробка" else "Впереди плотный поток", "${m(sg.from - s)}, поток ${sg.speedKmh.toInt()} км/ч")
        return cap
    }

    /** Advance by dt seconds. Returns true when the car has arrived. */
    fun step(route: Route, dt: Double): Boolean {
        if (s >= route.length) { v = 0.0; return true }
        limitKmh = limitAt(route, s)
        val cruise = cruiseAt(route, s, t) / 3.6
        val cap = brakingCap(route, t)
        val target = minOf(cruise, cap)
        val lim = limitKmh ?: 0.0
        val seg = route.segs.getOrNull(route.segIndexAt(s))
        when {
            cap < cruise && cap < v + 0.5 -> { why = capWhy; whySub = capSub }
            seg?.flow == Flow.JAM -> { why = "Пробка: едем рывками"; whySub = "поток около ${seg.speedKmh.toInt()} км/ч" }
            seg?.flow == Flow.DENSE -> { why = "Плотный поток"; whySub = "держимся скорости потока, ~${seg.speedKmh.toInt()} км/ч" }
            target - v > 1.5 -> { why = "Разгоняемся до ${(target * 3.6).toInt()} км/ч"; whySub = "ограничение ${lim.toInt()} км/ч" }
            else -> { why = "Едем по ограничению ${lim.toInt()} км/ч"; whySub = "дорога свободна" }
        }
        val accel = if (v < 14) 2.2 else if (v < 25) 1.3 else 0.8
        val dv = target - v
        v = if (dv > 0) v + minOf(dv, accel * dt) else v + maxOf(dv, -3.5 * dt)
        if (v < 0.05 && route.length - s < 3) v = 0.0
        // Never crawl to a dead stop far from the finish unless traffic says so.
        if (v < 0.3 && target > 1 && abs(dv) > 0) v = minOf(target, 0.3 + accel * dt)
        s = minOf(route.length, s + v * dt)
        t += dt
        return s >= route.length - 0.5
    }
}

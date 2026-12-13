package nav.core

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

data class Sample(val t: Double, val lat: Double, val lon: Double, val v: Double, val arr: Double)

/** A recorded trip. Times are seconds from the start; [arr] is the predicted arrival at that moment. */
data class Trip(
    val start: Long,
    val dest: String,
    val via: String,
    val meters: Double,
    val freeSec: Double,
    val simulated: Boolean,
    val samples: List<Sample>,
) {
    val durationSec get() = samples.lastOrNull()?.t ?: 0.0

    fun toJson(): JSONObject = JSONObject().apply {
        put("start", start); put("dest", dest); put("via", via); put("m", meters)
        put("free", freeSec); put("sim", simulated)
        val a = JSONArray()
        samples.forEach { a.put(JSONArray().put(r1(it.t)).put(r6(it.lat)).put(r6(it.lon)).put(r1(it.v)).put(r1(it.arr))) }
        put("s", a)
    }

    companion object {
        private fun r1(x: Double) = (x * 10).roundToInt() / 10.0
        private fun r6(x: Double) = Math.round(x * 1e6) / 1e6

        fun fromJson(o: JSONObject): Trip {
            val a = o.getJSONArray("s")
            val ss = (0 until a.length()).map {
                val r = a.getJSONArray(it)
                Sample(r.getDouble(0), r.getDouble(1), r.getDouble(2), r.getDouble(3), r.getDouble(4))
            }
            return Trip(o.getLong("start"), o.optString("dest"), o.optString("via"), o.optDouble("m", 0.0),
                o.optDouble("free", 0.0), o.optBoolean("sim", false), ss)
        }

        /** Keeps at most [max] samples, evenly thinned, always keeping the last one. */
        fun thin(s: List<Sample>, max: Int = 1800): List<Sample> {
            if (s.size <= max) return s
            val step = s.size.toDouble() / max
            val out = (0 until max).map { s[(it * step).toInt()] }.toMutableList()
            if (out.last() != s.last()) out[out.lastIndex] = s.last()
            return out
        }
    }
}

/** Everything the trip review screen shows. */
class TripStats(val trip: Trip) {
    private val s = trip.samples
    val tripMin = (trip.durationSec / 60).roundToInt()
    val km = trip.meters / 1000
    val maxV = s.maxOfOrNull { it.v } ?: 0.0
    val maxAtMin = maxOf(1, ((s.firstOrNull { it.v == maxV }?.t ?: 0.0) / 60).roundToInt())
    val vScaleMax = maxOf(60.0, kotlin.math.ceil(maxV / 10) * 10)
    val avg = if (trip.durationSec > 0) (km / (trip.durationSec / 3600)).roundToInt() else 0
    val movingAvg = s.filter { it.v > 3 }.let { m -> if (m.isEmpty()) 0 else m.sumOf { it.v }.div(m.size).roundToInt() }

    /** Seconds spent free / dense / jam, judged by own speed like the mockup. */
    val secByFlow = DoubleArray(3).also { arr ->
        for (i in 1 until s.size) arr[Flow.ofSpeed(s[i].v).ordinal] += s[i].t - s[i - 1].t
    }
    val pct: IntArray get() {
        val tot = secByFlow.sum().coerceAtLeast(1.0)
        return IntArray(3) { (secByFlow[it] / tot * 100).roundToInt() }
    }
    val freeMin = (trip.freeSec / 60).roundToInt()
    val lostMin = maxOf(0, tripMin - freeMin)

    /**
     * Runs of consecutive track pieces with the same flow, as sample index ranges.
     * The piece from sample i-1 to i takes the flow of sample i, as in the mockup.
     */
    val runs: List<Pair<IntRange, Flow>> = buildList {
        if (s.size < 2) return@buildList
        var start = 0
        var cur = Flow.ofSpeed(s[1].v)
        for (i in 2 until s.size) {
            val f = Flow.ofSpeed(s[i].v)
            if (f != cur) { add((start..i - 1) to cur); start = i - 1; cur = f }
        }
        add((start..s.lastIndex) to cur)
    }
}

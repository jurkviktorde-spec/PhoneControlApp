package nav.core

import org.json.JSONObject

/** HERE flexible polyline decoder (https://github.com/heremaps/flexible-polyline). */
object FlexPolyline {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    private val table = IntArray(128) { -1 }.also { t -> ALPHABET.forEachIndexed { i, c -> t[c.code] = i } }

    fun decode(s: String): List<LatLon> {
        var i = 0
        fun uvar(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                val v = table[s[i++].code].toLong()
                result = result or ((v and 0x1F) shl shift)
                if (v and 0x20 == 0L) return result
                shift += 5
            }
        }
        fun svar(): Long { val u = uvar(); return if (u and 1L != 0L) (u shr 1).inv() else u shr 1 }
        val version = uvar()
        require(version == 1L) { "unsupported flexible polyline version $version" }
        val header = uvar()
        val precision = (header and 15).toInt()
        val thirdDim = ((header shr 4) and 7).toInt()
        val f = Math.pow(10.0, precision.toDouble())
        val out = ArrayList<LatLon>()
        var lat = 0L; var lon = 0L
        while (i < s.length) {
            lat += svar(); lon += svar()
            if (thirdDim != 0) svar()
            out.add(LatLon(lat / f, lon / f))
        }
        return out
    }
}

/** Turns per-coordinate-pair speeds into merged traffic segments. */
internal object PairSegs {
    fun build(line: Polyline, kmh: DoubleArray, flow: Array<Flow>): List<Seg> {
        val out = ArrayList<Seg>()
        for (j in 0 until line.pts.size - 1) {
            val a = line.cum[j]; val b = line.cum[j + 1]
            if (b - a <= 0) continue
            val v = kmh[j].coerceIn(3.0, 140.0)
            val last = out.lastOrNull()
            if (last != null && last.flow == flow[j] && (last.length < 150 || kotlin.math.abs(last.speedKmh - v) / v < 0.15)) {
                val t = last.length / last.speedKmh + (b - a) / v
                out[out.lastIndex] = Seg(last.from, b, (b - last.from) / t, last.flow)
            } else out.add(Seg(a, b, v, flow[j]))
        }
        return out
    }
}

object Here {
    fun routes(key: String, from: LatLon, to: LatLon): List<Route> {
        val url = "https://router.hereapi.com/v8/routes?transportMode=car&origin=${from.lat},${from.lon}" +
            "&destination=${to.lat},${to.lon}&alternatives=2&lang=ru-RU" +
            "&return=polyline,summary,actions,instructions&spans=dynamicSpeedInfo,names,speedLimit&apiKey=${Http.enc(key)}"
        return parseRoutes(JSONObject(Http.get(url)))
    }

    fun parseRoutes(root: JSONObject): List<Route> {
        val rs = root.optJSONArray("routes") ?: return emptyList()
        return (0 until rs.length()).mapNotNull { runCatching { parseRoute(rs.getJSONObject(it)) }.getOrNull() }
    }

    private fun turnOf(action: String, dir: String, sev: String): Turn = when {
        action == "depart" -> Turn.DEPART
        action == "arrive" -> Turn.ARRIVE
        action.startsWith("roundabout") -> Turn.ROUNDABOUT
        action == "uTurn" -> Turn.UTURN
        dir == "left" -> if (sev == "light") Turn.SLIGHT_LEFT else if (sev == "heavy") Turn.SHARP_LEFT else Turn.LEFT
        dir == "right" -> if (sev == "light") Turn.SLIGHT_RIGHT else if (sev == "heavy") Turn.SHARP_RIGHT else Turn.RIGHT
        else -> Turn.STRAIGHT
    }

    fun parseRoute(r: JSONObject): Route? {
        val secs = r.getJSONArray("sections")
        val pts = ArrayList<LatLon>()
        val limits = ArrayList<SpeedLimit>()
        val maneuvers = ArrayList<Maneuver>()
        var travel = 0.0; var base = 0.0
        val sectionStart = ArrayList<Int>()
        val decoded = (0 until secs.length()).map { FlexPolyline.decode(secs.getJSONObject(it).getString("polyline")) }
        for ((k, d) in decoded.withIndex()) { sectionStart.add(pts.size); pts.addAll(if (k > 0) d.drop(1) else d) }
        if (pts.size < 2) return null
        val line = Polyline(pts)
        val pairKmh = DoubleArray(pts.size - 1) { 40.0 }
        val pairFlow = Array(pts.size - 1) { Flow.FREE }
        for (k in 0 until secs.length()) {
            val sec = secs.getJSONObject(k)
            val off = sectionStart[k] - (if (k > 0) 1 else 0)
            val sum = sec.optJSONObject("summary")
            travel += sum?.optDouble("duration", 0.0) ?: 0.0
            base += sum?.optDouble("baseDuration", sum.optDouble("duration", 0.0)) ?: 0.0
            val spans = sec.optJSONArray("spans")
            if (spans != null) for (i in 0 until spans.length()) {
                val sp = spans.getJSONObject(i)
                val from = off + sp.getInt("offset")
                val to = if (i + 1 < spans.length()) off + spans.getJSONObject(i + 1).getInt("offset") else off + decoded[k].size - 1
                val dyn = sp.optJSONObject("dynamicSpeedInfo")
                val traffic = dyn?.optDouble("trafficSpeed", Double.NaN)?.takeIf { !it.isNaN() }?.times(3.6)
                val freeV = dyn?.optDouble("baseSpeed", Double.NaN)?.takeIf { !it.isNaN() }?.times(3.6)
                val lim = sp.optDouble("speedLimit", Double.NaN).takeIf { !it.isNaN() && it > 0 }?.times(3.6)
                for (j in from until minOf(to, pairKmh.size)) {
                    if (traffic != null) pairKmh[j] = traffic
                    pairFlow[j] = flowOf(traffic, freeV)
                }
                if (lim != null && to > from) limits.add(SpeedLimit(line.cum[from.coerceIn(0, pts.lastIndex)], line.cum[to.coerceIn(0, pts.lastIndex)], Math.round(lim).toDouble()))
            }
            val acts = sec.optJSONArray("actions")
            if (acts != null) for (i in 0 until acts.length()) {
                val a = acts.getJSONObject(i)
                val idx = (off + a.optInt("offset", 0)).coerceIn(0, pts.lastIndex)
                val turn = turnOf(a.optString("action"), a.optString("direction"), a.optString("severity"))
                val nr = a.optJSONObject("nextRoad")
                val name = nr?.optJSONArray("name")?.optJSONObject(0)?.optString("value")
                    ?: nr?.optJSONArray("number")?.optJSONObject(0)?.optString("value") ?: ""
                maneuvers.add(Maneuver(line.cum[idx], turn, name, Texts.turn(turn, name)))
            }
        }
        val segs = PairSegs.build(line, pairKmh, pairFlow)
        val streets = RouteKit.streetsFrom(maneuvers)
        return Route(line, segs, maneuvers, streets, mergeLimits(limits), travel, base, RouteKit.viaName(streets, line.length), "here")
    }

    /** Traffic level from live vs free-flow speed, with the mockup's absolute thresholds as a floor. */
    internal fun flowOf(traffic: Double?, free: Double?): Flow {
        if (traffic == null) return Flow.FREE
        if (traffic < 12) return Flow.JAM
        if (free == null || free <= 0) return Flow.ofSpeed(traffic)
        val r = traffic / free
        return when { r < 0.4 -> Flow.JAM; r < 0.7 -> Flow.DENSE; else -> Flow.FREE }
    }

    internal fun mergeLimits(ls: List<SpeedLimit>): List<SpeedLimit> {
        val out = ArrayList<SpeedLimit>()
        for (l in ls.sortedBy { it.from }) {
            val last = out.lastOrNull()
            if (last != null && last.kmh == l.kmh && l.from - last.to < 1) out[out.lastIndex] = last.copy(to = l.to) else out.add(l)
        }
        return out
    }

    fun search(key: String, q: String, near: LatLon?): List<Place> {
        val at = near ?: LatLon(52.52, 13.405)
        val url = "https://discover.search.hereapi.com/v1/discover?at=${at.lat},${at.lon}&q=${Http.enc(q)}&lang=ru&limit=8&apiKey=${Http.enc(key)}"
        val items = JSONObject(Http.get(url)).optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).mapNotNull {
            val o = items.getJSONObject(it)
            val p = o.optJSONObject("position") ?: return@mapNotNull null
            val label = o.optJSONObject("address")?.optString("label").orEmpty()
            val title = o.optString("title")
            Place(title, if (label != title) label else "", LatLon(p.getDouble("lat"), p.getDouble("lng")))
        }
    }

    fun flowTiles(key: String) = "https://traffic.maps.hereapi.com/v3/flow/mc/{z}/{x}/{y}/png?apiKey=${Http.enc(key)}"
}

object Mapbox {
    fun routes(token: String, from: LatLon, to: LatLon): List<Route> {
        val url = "https://api.mapbox.com/directions/v5/mapbox/driving-traffic/${from.lon},${from.lat};${to.lon},${to.lat}" +
            "?alternatives=true&geometries=geojson&overview=full&steps=true&language=ru" +
            "&annotations=congestion_numeric,speed,maxspeed,distance,duration&access_token=${Http.enc(token)}"
        val root = JSONObject(Http.get(url))
        val arr = root.optJSONArray("routes") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { runCatching { Fallback.parseOsrm(arr.getJSONObject(it), source = "mapbox") }.getOrNull() }
    }

    /** Mapbox congestion_numeric 0–100: <40 low, 40–59 moderate, ≥60 heavy/severe. */
    internal fun flowOf(c: Int?, kmh: Double): Flow = when {
        c == null -> if (kmh < 12) Flow.JAM else Flow.FREE
        c >= 60 -> Flow.JAM
        c >= 40 -> Flow.DENSE
        else -> Flow.FREE
    }

    /** Mapbox traffic vector tiles; lines carry a "congestion" property. */
    fun trafficTiles(token: String) =
        "https://api.mapbox.com/v4/mapbox.mapbox-traffic-v1/{z}/{x}/{y}.vector.pbf?access_token=${Http.enc(token)}"
}

/**
 * Combines several providers' traffic on one route: for every ~100 m piece of the primary route it takes the
 * median speed and median traffic level of all providers whose route runs along the same road there.
 */
object Fusion {
    private const val PIECE = 100.0
    private const val MAX_OFFSET = 25.0

    fun fuse(primary: Route, others: Map<String, List<Route>>): Route {
        if (others.values.all { it.isEmpty() }) return primary
        val L = primary.length
        val n = maxOf(1, Math.ceil(L / PIECE).toInt())
        val cursor = HashMap<Route, Double>()
        val pieces = ArrayList<Seg>(n)
        val used = linkedSetOf(primary.source)
        for (k in 0 until n) {
            val a = k * L / n; val b = (k + 1) * L / n; val mid = (a + b) / 2
            val p = primary.line.pointAt(mid)
            val ps = primary.segs[primary.segIndexAt(mid)]
            val speeds = arrayListOf(ps.speedKmh)
            val flows = arrayListOf(ps.flow.ordinal)
            for ((name, list) in others) {
                var best: Pair<Seg, Double>? = null
                for (o in list) {
                    val c = cursor[o] ?: 0.0
                    val pr = o.line.project(p, (c - 300).coerceAtLeast(0.0), c + 3000)
                    val pr2 = if (pr.offset > MAX_OFFSET) o.line.project(p) else pr
                    if (pr2.offset <= MAX_OFFSET) {
                        cursor[o] = pr2.d
                        if (best == null || pr2.offset < best.second) best = o.segs[o.segIndexAt(pr2.d)] to pr2.offset
                    }
                }
                best?.let { speeds.add(it.first.speedKmh); flows.add(it.first.flow.ordinal); used.add(name) }
            }
            pieces.add(Seg(a, b, median(speeds), Flow.entries[medianInt(flows)]))
        }
        val segs = ArrayList<Seg>()
        for (s in pieces) {
            val last = segs.lastOrNull()
            if (last != null && last.flow == s.flow && kotlin.math.abs(last.speedKmh - s.speedKmh) / s.speedKmh < 0.12) {
                val t = last.length / last.speedKmh + s.length / s.speedKmh
                segs[segs.lastIndex] = Seg(last.from, s.to, (s.to - last.from) / t, s.flow)
            } else segs.add(s)
        }
        val travel = segs.sumOf { it.length / (it.speedKmh / 3.6) }
        return Route(primary.line, segs, primary.maneuvers, primary.streets, primary.limits, travel,
            minOf(primary.noTrafficSec, travel), primary.viaName, primary.source, used.toList())
    }

    private fun median(xs: List<Double>): Double {
        val s = xs.sorted(); val m = s.size / 2
        return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2
    }

    /** Median of traffic levels; on a tie between two providers, the worse level wins. */
    private fun medianInt(xs: List<Int>): Int { val s = xs.sorted(); return s[s.size / 2] }
}

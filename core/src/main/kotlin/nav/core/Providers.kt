package nav.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

data class Place(val title: String, val sub: String, val pos: LatLon) {
    fun toJson(): JSONObject = JSONObject().put("t", title).put("s", sub).put("lat", pos.lat).put("lon", pos.lon)
    companion object {
        fun fromJson(o: JSONObject) = Place(o.optString("t"), o.optString("s"), LatLon(o.getDouble("lat"), o.getDouble("lon")))
    }
}

class HttpException(val code: Int, msg: String) : IOException(msg)

object Http {
    fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        c.setRequestProperty("User-Agent", "Navigator-Android/0.1")
        c.setRequestProperty("Accept", "application/json")
        try {
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw HttpException(code, "HTTP $code: ${body.take(300)}")
            return body
        } finally {
            c.disconnect()
        }
    }

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}

/** Russian maneuver texts in the mockup's wording: "Направо на ул. Лесная". */
object Texts {
    fun turn(t: Turn, street: String): String {
        val on = if (street.isBlank()) "" else " на $street"
        return when (t) {
            Turn.LEFT -> "Налево$on"
            Turn.RIGHT -> "Направо$on"
            Turn.SLIGHT_LEFT -> "Левее$on"
            Turn.SLIGHT_RIGHT -> "Правее$on"
            Turn.SHARP_LEFT -> "Резко налево$on"
            Turn.SHARP_RIGHT -> "Резко направо$on"
            Turn.UTURN -> "Разворот$on"
            Turn.ROUNDABOUT -> "Круговое движение$on"
            Turn.STRAIGHT -> "Прямо$on"
            Turn.DEPART -> "Начало маршрута"
            Turn.ARRIVE -> "Прибытие"
        }
    }

    fun km(m: Double): String = String.format("%.1f", m / 1000).replace('.', ',')

    /** "350 м" under 1 km (rounded to 10 m), else "2,4 км". */
    fun dist(m: Double): String =
        if (m < 1000) "${maxOf(10, (m / 10).toInt() * 10)} м" else "${km(m)} км"
}

/** Viewer-independent helpers shared by both routing providers. */
internal object RouteKit {
    fun streetsFrom(maneuvers: List<Maneuver>): List<StreetSpan> =
        maneuvers.map { StreetSpan(it.at, it.street) }

    fun viaName(streets: List<StreetSpan>, length: Double): String {
        val byName = HashMap<String, Double>()
        for ((i, sp) in streets.withIndex()) {
            val end = streets.getOrNull(i + 1)?.from ?: length
            if (sp.name.isNotBlank()) byName[sp.name] = (byName[sp.name] ?: 0.0) + (end - sp.from)
        }
        return byName.maxByOrNull { it.value }?.key ?: ""
    }

    /** Rough legal limits when the provider has none: inside towns, outside and on motorways. */
    fun defaultLimits(at: LatLon): Triple<Double, Double, Double> =
        if (at.lon > 27) Triple(60.0, 90.0, 110.0) else Triple(50.0, 100.0, 130.0)
}

object TomTom {
    private const val BASE = "https://api.tomtom.com"

    /** Some accounts or API versions reject sectionType=speedLimit; remember and stop asking. */
    @Volatile var speedLimitSections = true

    fun routeUrl(key: String, from: LatLon, to: LatLon, headingDeg: Double?, withLimits: Boolean): String {
        val sb = StringBuilder("$BASE/routing/1/calculateRoute/${from.lat},${from.lon}:${to.lat},${to.lon}/json")
        sb.append("?key=").append(Http.enc(key))
        sb.append("&traffic=true&travelMode=car&routeType=fastest&maxAlternatives=2")
        sb.append("&computeTravelTimeFor=all&instructionsType=text&language=ru-RU&routeRepresentation=polyline")
        sb.append("&sectionType=traffic&sectionType=urban&sectionType=motorway")
        if (withLimits) sb.append("&sectionType=speedLimit")
        if (headingDeg != null) sb.append("&vehicleHeading=").append(((headingDeg % 360 + 360) % 360).toInt())
        return sb.toString()
    }

    fun routes(key: String, from: LatLon, to: LatLon, headingDeg: Double? = null): List<Route> {
        val body = try {
            Http.get(routeUrl(key, from, to, headingDeg, speedLimitSections))
        } catch (e: HttpException) {
            if (e.code == 400 && speedLimitSections) {
                speedLimitSections = false
                Http.get(routeUrl(key, from, to, headingDeg, false))
            } else throw e
        }
        return parseRoutes(JSONObject(body))
    }

    fun parseRoutes(root: JSONObject): List<Route> {
        val arr = root.optJSONArray("routes") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { parseRoute(arr.getJSONObject(it)) }
    }

    private fun turnOf(m: String): Turn = when {
        m.contains("UTURN") -> Turn.UTURN
        m.startsWith("ROUNDABOUT") -> Turn.ROUNDABOUT
        m.startsWith("ARRIVE") -> Turn.ARRIVE
        m == "DEPART" -> Turn.DEPART
        m == "SHARP_LEFT" -> Turn.SHARP_LEFT
        m == "SHARP_RIGHT" -> Turn.SHARP_RIGHT
        m == "TURN_LEFT" -> Turn.LEFT
        m == "TURN_RIGHT" -> Turn.RIGHT
        m.contains("LEFT") -> Turn.SLIGHT_LEFT
        m.contains("RIGHT") -> Turn.SLIGHT_RIGHT
        else -> Turn.STRAIGHT
    }

    fun parseRoute(r: JSONObject): Route? {
        val pts = ArrayList<LatLon>()
        val legs = r.optJSONArray("legs") ?: return null
        for (l in 0 until legs.length()) {
            val p = legs.getJSONObject(l).getJSONArray("points")
            for (i in 0 until p.length()) {
                val o = p.getJSONObject(i)
                val ll = LatLon(o.getDouble("latitude"), o.getDouble("longitude"))
                pts.add(ll) // keep every point: TomTom's point indexes count them all
            }
        }
        if (pts.size < 2) return null
        val line = Polyline(pts)
        val L = line.length
        val sum = r.getJSONObject("summary")
        val provLen = sum.optDouble("lengthInMeters", L).takeIf { it > 0 } ?: L
        val k = L / provLen
        fun at(idx: Int, offset: Double): Double =
            if (idx in pts.indices) line.cum[idx] else (offset * k).coerceIn(0.0, L)

        val travel = sum.optDouble("travelTimeInSeconds", L / 10)
        val noTraffic = sum.optDouble("noTrafficTravelTimeInSeconds",
            travel - sum.optDouble("trafficDelayInSeconds", 0.0))

        // Maneuvers and per-interval travel times from the guidance.
        val maneuvers = ArrayList<Maneuver>()
        val intervals = ArrayList<SegBuilder.Interval>()
        val ins = r.optJSONObject("guidance")?.optJSONArray("instructions")
        if (ins != null) {
            var prevAt = 0.0
            var prevT = 0.0
            for (i in 0 until ins.length()) {
                val o = ins.getJSONObject(i)
                val d = at(o.optInt("pointIndex", -1), o.optDouble("routeOffsetInMeters", 0.0))
                val tt = o.optDouble("travelTimeInSeconds", prevT)
                if (d > prevAt) intervals.add(SegBuilder.Interval(prevAt, d, (tt - prevT).coerceAtLeast(1.0)))
                prevAt = maxOf(prevAt, d); prevT = maxOf(prevT, tt)
                val turn = turnOf(o.optString("maneuver"))
                var street = o.optString("street")
                if (street.isBlank()) {
                    val rn = o.optJSONArray("roadNumbers")
                    if (rn != null && rn.length() > 0) street = rn.getString(0)
                }
                maneuvers.add(Maneuver(d, turn, street, Texts.turn(turn, street)))
            }
            if (prevAt < L) intervals.add(SegBuilder.Interval(prevAt, L, (travel - prevT).coerceAtLeast(1.0)))
        }
        if (intervals.isEmpty()) intervals.add(SegBuilder.Interval(0.0, L, travel))

        // Traffic incidents, limits and road types from the sections.
        val overlays = ArrayList<SegBuilder.Overlay>()
        val limits = ArrayList<SpeedLimit>()
        val urban = ArrayList<ClosedFloatingPointRange<Double>>()
        val motorway = ArrayList<ClosedFloatingPointRange<Double>>()
        val secs = r.optJSONArray("sections") ?: JSONArray()
        for (i in 0 until secs.length()) {
            val o = secs.getJSONObject(i)
            val a = at(o.optInt("startPointIndex", -1), 0.0)
            val b = at(o.optInt("endPointIndex", -1), 0.0)
            if (b <= a) continue
            when (o.optString("sectionType")) {
                "TRAFFIC" -> {
                    val cat = o.optString("simpleCategory")
                    val mag = o.optInt("magnitudeOfDelay", 0)
                    val sp = o.optDouble("effectiveSpeedInKmh", Double.NaN).takeIf { !it.isNaN() }
                    val delay = o.optDouble("delayInSeconds", 0.0)
                    val closed = cat == "ROAD_CLOSURE"
                    val flow = when {
                        closed || mag >= 3 -> Flow.JAM
                        sp != null && sp < 18 -> Flow.JAM
                        mag == 2 && (sp ?: 99.0) < 25 -> Flow.JAM
                        else -> Flow.DENSE
                    }
                    overlays.add(SegBuilder.Overlay(a, b, if (closed) 3.0 else sp, delay, flow))
                }
                "SPEED_LIMIT" -> o.optDouble("maxSpeedLimitInKmh", Double.NaN).takeIf { !it.isNaN() && it > 0 }
                    ?.let { limits.add(SpeedLimit(a, b, it)) }
                "URBAN" -> urban.add(a..b)
                "MOTORWAY" -> motorway.add(a..b)
            }
        }
        if (limits.isEmpty()) limits.addAll(guessLimits(L, urban, motorway, pts.first()))

        val segs = SegBuilder.build(L, intervals, overlays)
        val streets = RouteKit.streetsFrom(maneuvers)
        return Route(line, segs, maneuvers, streets, limits.sortedBy { it.from }, travel, noTraffic,
            RouteKit.viaName(streets, L), "tomtom")
    }

    private fun guessLimits(
        L: Double, urban: List<ClosedFloatingPointRange<Double>>, motorway: List<ClosedFloatingPointRange<Double>>, at: LatLon,
    ): List<SpeedLimit> {
        val (u, rural, mw) = RouteKit.defaultLimits(at)
        val cuts = sortedSetOf(0.0, L)
        (urban + motorway).forEach { cuts.add(it.start); cuts.add(it.endInclusive) }
        val p = cuts.toList()
        return (0 until p.size - 1).map { j ->
            val mid = (p[j] + p[j + 1]) / 2
            val lim = when {
                motorway.any { mid in it } -> mw
                urban.any { mid in it } -> u
                else -> rural
            }
            SpeedLimit(p[j], p[j + 1], lim)
        }
    }

    fun search(key: String, q: String, near: LatLon?): List<Place> {
        val sb = StringBuilder("$BASE/search/2/search/${Http.enc(q)}.json?key=${Http.enc(key)}&language=ru-RU&limit=8&typeahead=true")
        if (near != null) sb.append("&lat=${near.lat}&lon=${near.lon}")
        val res = JSONObject(Http.get(sb.toString())).optJSONArray("results") ?: return emptyList()
        return (0 until res.length()).mapNotNull {
            val o = res.getJSONObject(it)
            val pos = o.optJSONObject("position") ?: return@mapNotNull null
            val addr = o.optJSONObject("address")
            val free = addr?.optString("freeformAddress").orEmpty()
            val poi = o.optJSONObject("poi")?.optString("name").orEmpty()
            val title = poi.ifBlank { free }
            val sub = if (poi.isNotBlank()) free else addr?.optString("municipality").orEmpty()
            Place(title, sub, LatLon(pos.getDouble("lat"), pos.getDouble("lon")))
        }
    }

    /** Raster traffic flow tiles in the dark style. */
    fun flowTiles(key: String) =
        "$BASE/traffic/map/4/tile/flow/relative0-dark/{z}/{x}/{y}.png?key=${Http.enc(key)}&tileSize=256&thickness=6"
}

/** Free fallback: OSRM for routes (no live traffic) and Photon for search. */
object Fallback {
    fun routes(from: LatLon, to: LatLon): List<Route> {
        val url = "https://router.project-osrm.org/route/v1/driving/${from.lon},${from.lat};${to.lon},${to.lat}" +
            "?overview=full&geometries=geojson&steps=true&alternatives=true&annotations=maxspeed"
        val root = JSONObject(Http.get(url))
        val arr = root.optJSONArray("routes") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { parseOsrm(arr.getJSONObject(it)) }
    }

    private fun turnOf(type: String, mod: String): Turn = when {
        type == "depart" -> Turn.DEPART
        type == "arrive" -> Turn.ARRIVE
        type == "roundabout" || type == "rotary" -> Turn.ROUNDABOUT
        mod == "uturn" -> Turn.UTURN
        mod == "sharp left" -> Turn.SHARP_LEFT
        mod == "sharp right" -> Turn.SHARP_RIGHT
        mod == "left" -> Turn.LEFT
        mod == "right" -> Turn.RIGHT
        mod == "slight left" -> Turn.SLIGHT_LEFT
        mod == "slight right" -> Turn.SLIGHT_RIGHT
        else -> Turn.STRAIGHT
    }

    fun parseOsrm(r: JSONObject, source: String = "demo"): Route? {
        val coords = r.getJSONObject("geometry").getJSONArray("coordinates")
        val pts = (0 until coords.length()).map { val c = coords.getJSONArray(it); LatLon(c.getDouble(1), c.getDouble(0)) }
        if (pts.size < 2) return null
        val line = Polyline(pts)
        val L = line.length
        val total = r.optDouble("distance", L).takeIf { it > 0 } ?: L
        val k = L / total
        val maneuvers = ArrayList<Maneuver>()
        val intervals = ArrayList<SegBuilder.Interval>()
        val overlays = ArrayList<SegBuilder.Overlay>()
        var d = 0.0
        val legs = r.getJSONArray("legs")
        val limits = ArrayList<SpeedLimit>()
        var pairKmh: DoubleArray? = null
        var pairFlow: Array<Flow>? = null
        for (l in 0 until legs.length()) {
            val leg = legs.getJSONObject(l)
            val steps = leg.getJSONArray("steps")
            for (i in 0 until steps.length()) {
                val st = steps.getJSONObject(i)
                val m = st.getJSONObject("maneuver")
                val turn = turnOf(m.optString("type"), m.optString("modifier"))
                val name = st.optString("name").ifBlank { st.optString("ref") }
                if (!(turn == Turn.STRAIGHT && m.optString("type") == "continue" && maneuvers.lastOrNull()?.street == name))
                    maneuvers.add(Maneuver(d, turn, name, Texts.turn(turn, name)))
                val len = st.optDouble("distance", 0.0) * k
                val dur = st.optDouble("duration", 0.0)
                if (len > 0) {
                    intervals.add(SegBuilder.Interval(d, d + len, dur.coerceAtLeast(1.0)))
                    if (source != "demo") { d += len; continue }
                    // Demo traffic: deterministic made-up jams so the UI can be tried without a key.
                    val h = abs((name.hashCode() * 31 + i * 7919 + (System.currentTimeMillis() / 3_600_000).toInt()) % 100)
                    if (len > 300 && h < 30) {
                        val jam = h < 11
                        overlays.add(SegBuilder.Overlay(d + len * 0.2, d + len * 0.8, if (jam) 10.0 else 26.0, 0.0,
                            if (jam) Flow.JAM else Flow.DENSE))
                    }
                }
                d += len
            }
            val ann = leg.optJSONObject("annotation")
            val spd = ann?.optJSONArray("speed")
            if (source == "mapbox" && spd != null && spd.length() == pts.size - 1) {
                val cong = ann.optJSONArray("congestion_numeric")
                pairKmh = DoubleArray(spd.length()) { spd.optDouble(it, 10.0) * 3.6 }
                pairFlow = Array(spd.length()) {
                    val c = cong?.let { a -> if (a.isNull(it)) null else a.optInt(it) }
                    Mapbox.flowOf(c, pairKmh!![it])
                }
            }
            // Speed limits from OSM maxspeed tags, one per pair of coordinates.
            val ms = ann?.optJSONArray("maxspeed")
            if (ms != null && ms.length() == pts.size - 1) {
                for (j in 0 until ms.length()) {
                    val o = ms.optJSONObject(j) ?: continue
                    if (!o.has("speed")) continue
                    var v = o.getDouble("speed")
                    if (o.optString("unit") == "mph") v *= 1.609
                    val a = line.cum[j]; val b = line.cum[j + 1]
                    val last = limits.lastOrNull()
                    if (last != null && last.kmh == v && abs(last.to - a) < 0.5) limits[limits.lastIndex] = last.copy(to = b)
                    else limits.add(SpeedLimit(a, b, v))
                }
            }
        }
        val pk = pairKmh
        val pf = pairFlow
        val segs = if (pk != null && pf != null) PairSegs.build(line, pk, pf) else SegBuilder.build(L, intervals, overlays)
        val travel = if (source == "mapbox") r.optDouble("duration", segs.sumOf { it.length / (it.speedKmh / 3.6) })
            else segs.sumOf { it.length / (it.speedKmh / 3.6) }
        val free = if (source == "mapbox") r.optDouble("duration_typical", travel) else r.optDouble("duration", travel)
        val streets = RouteKit.streetsFrom(maneuvers)
        return Route(line, segs, maneuvers, streets, limits, travel, free,
            RouteKit.viaName(streets, L), source)
    }

    fun search(q: String, near: LatLon?): List<Place> {
        val sb = StringBuilder("https://photon.komoot.io/api/?q=${Http.enc(q)}&limit=8")
        if (near != null) sb.append("&lat=${near.lat}&lon=${near.lon}")
        val fs = JSONObject(Http.get(sb.toString())).optJSONArray("features") ?: return emptyList()
        return (0 until fs.length()).map {
            val f = fs.getJSONObject(it)
            val c = f.getJSONObject("geometry").getJSONArray("coordinates")
            val p = f.getJSONObject("properties")
            val street = listOf(p.optString("street"), p.optString("housenumber")).filter { s -> s.isNotBlank() }.joinToString(" ")
            val name = p.optString("name")
            val title = name.ifBlank { street.ifBlank { p.optString("city") } }
            val sub = listOf(if (name.isNotBlank()) street else "", p.optString("city"), p.optString("country"))
                .filter { s -> s.isNotBlank() }.joinToString(", ")
            Place(title, sub, LatLon(c.getDouble(1), c.getDouble(0)))
        }
    }
}

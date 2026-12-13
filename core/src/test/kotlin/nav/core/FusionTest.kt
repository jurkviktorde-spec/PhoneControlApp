package nav.core

import org.json.JSONObject
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FusionTest {
    private val line = Polyline(listOf(LatLon(52.5, 13.4), LatLon(52.5, 13.4295)))

    private fun r(src: String, vararg segs: Seg) =
        Route(line, segs.toList(), emptyList(), emptyList(), emptyList(), 0.0, line.length / (50 / 3.6), "", src)

    @Test fun flexPolylineReadmeExample() {
        val pts = FlexPolyline.decode("BFoz5xJ67i1B1B7PzIhaxL7Y")
        assertEquals(4, pts.size)
        assertEquals(50.10228, pts[0].lat, 1e-5); assertEquals(8.69821, pts[0].lon, 1e-5)
        assertEquals(50.09878, pts[3].lat, 1e-5); assertEquals(8.68752, pts[3].lon, 1e-5)
    }

    @Test fun medianOfThreeProvidersIgnoresTheOutlier() {
        val L = line.length
        val a = r("tomtom", Seg(0.0, L, 50.0, Flow.FREE))
        val b = r("here", Seg(0.0, 1000.0, 10.0, Flow.JAM), Seg(1000.0, L, 48.0, Flow.FREE))
        val c = r("mapbox", Seg(0.0, L, 52.0, Flow.FREE))
        val f = Fusion.fuse(a, mapOf("here" to listOf(b), "mapbox" to listOf(c)))
        assertEquals(listOf("tomtom", "here", "mapbox"), f.sources)
        // HERE alone sees a jam on the first km: the median keeps it free.
        assertTrue(f.segs.all { it.flow == Flow.FREE }, "${f.segs}")
        assertEquals(L / (50 / 3.6), f.travelSec, 15.0)
    }

    @Test fun twoProvidersAgreeingOnAJamWin() {
        val L = line.length
        val a = r("tomtom", Seg(0.0, 1000.0, 9.0, Flow.JAM), Seg(1000.0, L, 50.0, Flow.FREE))
        val b = r("here", Seg(0.0, 1000.0, 11.0, Flow.JAM), Seg(1000.0, L, 50.0, Flow.FREE))
        val c = r("mapbox", Seg(0.0, L, 50.0, Flow.FREE))
        val f = Fusion.fuse(a, mapOf("here" to listOf(b), "mapbox" to listOf(c)))
        val jam = f.segs.filter { it.flow == Flow.JAM }
        assertTrue(jam.isNotEmpty() && abs(jam.last().to - 1000) <= 100, "${f.segs}")
        assertEquals(11.0, jam.first().speedKmh, 1.0)
    }

    @Test fun ignoresProvidersOnOtherRoads() {
        val far = Polyline(listOf(LatLon(52.51, 13.4), LatLon(52.51, 13.4295)))
        val other = Route(far, listOf(Seg(0.0, far.length, 5.0, Flow.JAM)), emptyList(), emptyList(), emptyList(), 0.0, 0.0, "", "here")
        val a = r("tomtom", Seg(0.0, line.length, 50.0, Flow.FREE))
        val f = Fusion.fuse(a, mapOf("here" to listOf(other)))
        assertEquals(listOf("tomtom"), f.sources)
        assertTrue(f.segs.all { it.flow == Flow.FREE })
    }

    @Test fun parsesHereRoute() {
        // Two points ~2 km apart encoded with precision 5.
        val json = JSONObject("""{"routes":[{"sections":[{"polyline":"${encode(listOf(LatLon(52.5, 13.4), LatLon(52.5, 13.415), LatLon(52.5, 13.4295)))}",
          "summary":{"duration":300,"baseDuration":180,"length":2000},
          "actions":[{"action":"depart","offset":0},{"action":"turn","direction":"left","severity":"quite","offset":1,"nextRoad":{"name":[{"value":"B-Str"}]}},{"action":"arrive","offset":2}],
          "spans":[{"offset":0,"dynamicSpeedInfo":{"trafficSpeed":2.5,"baseSpeed":13.9},"speedLimit":13.89},{"offset":1,"dynamicSpeedInfo":{"trafficSpeed":13.0,"baseSpeed":13.9},"speedLimit":13.89}]}]}]}""")
        val r = Here.parseRoutes(json).single()
        assertEquals("here", r.source)
        assertEquals(Flow.JAM, r.segs.first().flow)
        assertEquals(Flow.FREE, r.segs.last().flow)
        assertEquals(50.0, r.limitAt(10.0))
        assertEquals("Налево на B-Str", r.nextManeuver(10.0).text)
        assertEquals(120.0, r.delaySec, 1e-6)
    }

    /** Test-only flexible polyline encoder (precision 5, 2D). */
    private fun encode(pts: List<LatLon>): String {
        val abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val sb = StringBuilder()
        fun u(v0: Long) { var v = v0; while (v > 0x1F) { sb.append(abc[((v and 0x1F) or 0x20).toInt()]); v = v shr 5 }; sb.append(abc[v.toInt()]) }
        fun s(v: Long) = u(if (v < 0) (v shl 1).inv() else v shl 1)
        u(1); u(5)
        var la = 0L; var lo = 0L
        for (p in pts) { val a = Math.round(p.lat * 1e5); val b = Math.round(p.lon * 1e5); s(a - la); s(b - lo); la = a; lo = b }
        return sb.toString()
    }
}

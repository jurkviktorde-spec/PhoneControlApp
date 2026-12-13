package nav.core

import org.json.JSONObject
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CoreTest {
    // A 2 km east-west street, then 1 km north: one right... actually a left turn going north from eastbound.
    private val a = LatLon(52.5000, 13.4000)
    private val b = LatLon(52.5000, 13.4295) // ≈ 2 km east
    private val c = LatLon(52.5090, 13.4295) // ≈ 1 km north

    private fun route(jam: Boolean = false): Route {
        val line = Polyline(listOf(a, b, c))
        val L = line.length
        val turnAt = line.cum[1]
        val ivs = listOf(SegBuilder.Interval(0.0, turnAt, turnAt / (50 / 3.6)), SegBuilder.Interval(turnAt, L, (L - turnAt) / (50 / 3.6)))
        val ovs = if (jam) listOf(SegBuilder.Overlay(500.0, 1000.0, 10.0, 0.0, Flow.JAM)) else emptyList()
        val segs = SegBuilder.build(L, ivs, ovs)
        val man = listOf(Maneuver(0.0, Turn.DEPART, "A-Str", ""), Maneuver(turnAt, Turn.LEFT, "B-Str", "Налево на B-Str"), Maneuver(L, Turn.ARRIVE, "", ""))
        return Route(line, segs, man, man.map { StreetSpan(it.at, it.street) }, listOf(SpeedLimit(0.0, L, 50.0)),
            segs.sumOf { it.length / (it.speedKmh / 3.6) }, L / (50 / 3.6), "A-Str", "test")
    }

    @Test fun polylineBasics() {
        val line = Polyline(listOf(a, b, c))
        assertTrue(abs(line.cum[1] - 2000) < 20, "first leg ≈ 2 km, got ${line.cum[1]}")
        val p = line.pointAt(1000.0)
        val pr = line.project(LatLon(p.lat + 0.0002, p.lon))
        assertTrue(abs(pr.d - 1000) < 2, "projection along, got ${pr.d}")
        assertTrue(abs(pr.offset - 22) < 2, "projection offset ≈ 22 m, got ${pr.offset}")
        assertTrue(abs(line.bearingAt(100.0) - 90) < 1)
        assertTrue(abs(line.bearingAt(line.cum[1] + 100) - 0) < 1)
    }

    @Test fun segBuilderKeepsTotalTime() {
        val r = route(jam = true)
        assertEquals(0.0, r.segs.first().from)
        assertEquals(r.length, r.segs.last().to, 1e-6)
        for (i in 1 until r.segs.size) assertEquals(r.segs[i - 1].to, r.segs[i].from, 1e-6)
        val jam = r.segs.first { it.flow == Flow.JAM }
        assertEquals(10.0, jam.speedKmh, 1e-6)
        // When the provider's interval time includes the jam, the rest of it gets faster.
        val ivs = listOf(SegBuilder.Interval(0.0, 2000.0, 300.0))
        val segs = SegBuilder.build(2000.0, ivs, listOf(SegBuilder.Overlay(500.0, 1000.0, 10.0, 0.0, Flow.JAM)))
        val free = segs.first { it.flow == Flow.FREE }
        assertEquals(1500.0 / (300.0 - 180.0) * 3.6, free.speedKmh, 0.1)
    }

    @Test fun etaBlendsCurrentSpeedOnCurrentStretch() {
        val r = route()
        val atRest = Eta.remainingSec(r, 0.0, 0.0)
        assertEquals(r.length / (50 / 3.6), atRest, 5.0)
        val fast = Eta.remainingSec(r, 0.0, 100.0)
        assertTrue(fast < atRest)
        val jam = route(jam = true)
        assertTrue(Eta.remainingSec(jam, 0.0, 0.0) > atRest + 100, "jam adds time")
    }

    @Test fun simulatorObeysLimitAndBrakesForTurn() {
        val r = route()
        val sim = Simulator()
        var maxV = 0.0
        var vAtTurn = 99.0
        val turnAt = r.maneuvers[1].at
        var steps = 0
        while (!sim.step(r, 0.25) && steps < 20_000) {
            maxV = maxOf(maxV, sim.vKmh)
            if (abs(sim.s - turnAt) < 8) vAtTurn = minOf(vAtTurn, sim.vKmh)
            steps++
        }
        assertTrue(steps < 20_000, "arrives")
        assertTrue(maxV <= 50.5, "keeps to 50, max $maxV")
        assertTrue(maxV > 40, "actually drives near the limit, max $maxV")
        assertTrue(vAtTurn < 30, "slows for the left turn, $vAtTurn")
        // About 3 km at up to 50 km/h: between 3.5 and 6 minutes.
        assertTrue(sim.t in 210.0..360.0, "time ${sim.t}")
    }

    @Test fun simulatorCrawlsInJam() {
        val r = route(jam = true)
        val sim = Simulator()
        var inJam = 0.0; var n = 0
        while (!sim.step(r, 0.25)) { if (sim.s in 550.0..950.0) { inJam += sim.vKmh; n++ } }
        assertTrue(inJam / n < 20, "average in jam ${inJam / n}")
    }

    @Test fun parsesTomTomRoute() {
        val json = JSONObject("""
        {"routes":[{"summary":{"lengthInMeters":3000,"travelTimeInSeconds":400,"noTrafficTravelTimeInSeconds":250,"trafficDelayInSeconds":150},
          "legs":[{"points":[{"latitude":52.5,"longitude":13.4},{"latitude":52.5,"longitude":13.4295},{"latitude":52.509,"longitude":13.4295}]}],
          "sections":[{"startPointIndex":0,"endPointIndex":1,"sectionType":"TRAFFIC","simpleCategory":"JAM","effectiveSpeedInKmh":12,"delayInSeconds":120,"magnitudeOfDelay":3},
                      {"startPointIndex":0,"endPointIndex":2,"sectionType":"URBAN"}],
          "guidance":{"instructions":[
            {"routeOffsetInMeters":0,"travelTimeInSeconds":0,"pointIndex":0,"maneuver":"DEPART","street":"A-Str"},
            {"routeOffsetInMeters":2000,"travelTimeInSeconds":330,"pointIndex":1,"maneuver":"TURN_LEFT","street":"B-Str"},
            {"routeOffsetInMeters":3000,"travelTimeInSeconds":400,"pointIndex":2,"maneuver":"ARRIVE"}]}}]}
        """)
        val r = TomTom.parseRoutes(json).single()
        assertEquals("tomtom", r.source)
        assertEquals(150.0, r.delaySec, 1e-6)
        assertEquals(Turn.LEFT, r.nextManeuver(10.0).turn)
        assertEquals("Налево на B-Str", r.nextManeuver(10.0).text)
        assertEquals(Flow.JAM, r.segs.first().flow)
        assertEquals(50.0, r.limitAt(100.0))
        assertEquals("A-Str", r.streetAt(100.0))
        assertEquals("B-Str", r.streetAt(2500.0))
    }

    @Test fun tripRoundTripAndStats() {
        val ss = (0..120).map { Sample(it * 5.0, 52.5 + it * 1e-4, 13.4, if (it in 40..60) 10.0 else 45.0, 700.0) }
        val trip = Trip(0L, "Дом", "A-Str", 6000.0, 480.0, true, ss)
        val back = Trip.fromJson(JSONObject(trip.toJson().toString()))
        assertEquals(trip.samples.size, back.samples.size)
        val st = TripStats(back)
        assertEquals(10, st.tripMin)
        assertEquals(Flow.FREE, st.runs.first().second)
        assertEquals(3, st.runs.size)
        assertEquals(st.runs.last().first.last, ss.lastIndex)
        assertTrue(st.secByFlow[Flow.JAM.ordinal] > 90)
        assertEquals(2, st.lostMin)
    }

    @Test fun formats() {
        assertEquals("350 м", Texts.dist(356.0))
        assertEquals("2,4 км", Texts.dist(2412.0))
    }
}

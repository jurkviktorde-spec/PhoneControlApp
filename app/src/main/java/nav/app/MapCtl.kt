package nav.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import nav.core.Flow
import nav.core.LatLon
import nav.core.Route
import nav.core.Here
import nav.core.Mapbox
import nav.core.TomTom
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleOpacity
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.iconAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.iconAnchor
import org.maplibre.android.style.layers.PropertyFactory.iconIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.iconImage
import org.maplibre.android.style.layers.PropertyFactory.iconPitchAlignment
import org.maplibre.android.style.layers.PropertyFactory.iconRotate
import org.maplibre.android.style.layers.PropertyFactory.iconRotationAlignment
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineDasharray
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.rasterOpacity
import org.maplibre.android.style.layers.PropertyFactory.visibility
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.android.style.sources.VectorSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/** Draws routes, traffic, the car and recorded tracks on the MapLibre map, in the mockup's colors. */
class MapCtl(private val map: MapLibreMap, private val style: Style, private val density: Float) {
    companion object {
        const val MINT = "#7EE3CF"
        const val AMBER = "#F2B36B"
        const val RED = "#FF6B6B"
        const val PERI = "#93A8FF"
        const val BG = "#0A0F1E"
        fun flowColor(f: Flow) = when (f) { Flow.FREE -> MINT; Flow.DENSE -> AMBER; Flow.JAM -> RED }
    }

    private val empty = FeatureCollection.fromFeatures(emptyList())
    private fun src(id: String) = GeoJsonSource(id, empty).also { style.addSource(it) }
    private val alt = src("alt")
    private val casing = src("casing")
    private val segs = src("segs")
    private val passed = src("passed")
    private val track = src("track")
    private val trackStart = src("track-start")
    private var trafficKey: String? = null

    init {
        val round = arrayOf(lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND))
        style.addLayer(LineLayer("alt", "alt").withProperties(*round, lineColor("rgba(255,255,255,0.30)"), lineWidth(6f), lineDasharray(arrayOf(0.35f, 1.7f))))
        style.addLayer(LineLayer("casing", "casing").withProperties(*round, lineColor(BG), lineWidth(14f), lineOpacity(0.85f)))
        style.addLayer(LineLayer("segs", "segs").withProperties(*round, lineColor(Expression.get("c")), lineWidth(8f)))
        style.addLayer(LineLayer("passed", "passed").withProperties(*round, lineColor("rgba(255,255,255,0.20)"), lineWidth(8f)))
        style.addLayer(LineLayer("track-casing", "track").withProperties(*round, lineColor(BG), lineWidth(14f), lineOpacity(0.85f)))
        style.addLayer(LineLayer("track", "track").withProperties(*round, lineColor(Expression.get("c")), lineWidth(8f)))
        style.addLayer(CircleLayer("track-start", "track-start").withProperties(circleRadius(7f), circleColor(BG), circleStrokeColor("#EEF1F8"), circleStrokeWidth(3f)))
        map.addOnCameraMoveListener { project() }
        map.addOnCameraIdleListener { project() }
    }

    // The car and the destination pin are drawn by Compose over the map (MapMarks), not as MapLibre
    // icon symbols: icon symbols on a rotated (heading-up) map crashed the GL driver on the emulator.
    private var carAt: LatLon? = null
    private var carBearing = 0.0
    private var pinAt: LatLon? = null
    var marks by mutableStateOf(Marks())
        private set
    var haloOn by mutableStateOf(true)
        private set

    private fun project() {
        val pr = map.projection
        val cam = map.cameraPosition.bearing
        marks = Marks(
            car = carAt?.let { pr.toScreenLocation(LatLng(it.lat, it.lon)).let { q -> Offset(q.x, q.y) } },
            carRot = (carBearing - cam).toFloat(),
            pin = pinAt?.let { pr.toScreenLocation(LatLng(it.lat, it.lon)).let { q -> Offset(q.x, q.y) } },
        )
    }

    fun dispose() {}

    fun halo(on: Boolean) { haloOn = on }

    private fun ll(p: LatLon) = Point.fromLngLat(p.lon, p.lat)
    private fun line(pts: List<LatLon>) = LineString.fromLngLats(pts.map { ll(it) })

    /** City traffic layer under the route: Mapbox vector lines in our colors, else TomTom or HERE raster tiles. */
    fun setTraffic(tomtom: String, here: String, mapbox: String, on: Boolean) {
        val want = when {
            !on -> null
            mapbox.isNotBlank() -> "mb:$mapbox"
            tomtom.isNotBlank() -> "tt:$tomtom"
            here.isNotBlank() -> "he:$here"
            else -> null
        }
        if (want == trafficKey) return
        style.getLayer("traffic")?.let { style.removeLayer(it) }
        style.getSource("traffic")?.let { style.removeSource(it) }
        trafficKey = want
        if (want == null) return
        val key = want.substring(3)
        when (want.take(3)) {
            "mb:" -> {
                val ts = TileSet("2.2.0", Mapbox.trafficTiles(key)).apply { setMinZoom(0f); setMaxZoom(16f) }
                style.addSource(VectorSource("traffic", ts))
                val c = Expression.get("congestion")
                style.addLayerBelow(LineLayer("traffic", "traffic").withProperties(
                    lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
                    lineColor(Expression.match(c, Expression.color(android.graphics.Color.parseColor(MINT)),
                        Expression.stop("moderate", Expression.color(android.graphics.Color.parseColor(AMBER))),
                        Expression.stop("heavy", Expression.color(android.graphics.Color.parseColor(RED))),
                        Expression.stop("severe", Expression.color(android.graphics.Color.parseColor("#C0392B"))))),
                    lineWidth(3f), lineOpacity(0.55f)).apply { sourceLayer = "traffic" }, "alt")
            }
            else -> {
                val url = if (want.startsWith("tt:")) TomTom.flowTiles(key) else Here.flowTiles(key)
                style.addSource(RasterSource("traffic", TileSet("2.2.0", url), 256))
                style.addLayerBelow(RasterLayer("traffic", "traffic").withProperties(rasterOpacity(0.55f)), "alt")
            }
        }
    }

    /** Selected route colored by traffic (periwinkle when traffic is off), alternatives dashed. */
    fun showRoutes(main: Route?, alts: List<Route>, trafficOn: Boolean, from: Double = 0.0) {
        if (main == null) {
            listOf(alt, casing, segs).forEach { it.setGeoJson(empty) }
            pinAt = null; project()
            return
        }
        alt.setGeoJson(FeatureCollection.fromFeatures(alts.map { Feature.fromGeometry(line(it.line.pts)) }))
        casing.setGeoJson(Feature.fromGeometry(line(main.line.slice(from, main.length))))
        val fs = main.segs.filter { it.to > from }.map { sg ->
            Feature.fromGeometry(line(main.line.slice(maxOf(from, sg.from), sg.to))).also {
                it.addStringProperty("c", if (trafficOn) flowColor(sg.flow) else PERI)
            }
        }
        segs.setGeoJson(FeatureCollection.fromFeatures(fs))
        pinAt = main.line.pts.last(); project()
    }

    fun setPassed(pts: List<LatLon>) {
        passed.setGeoJson(if (pts.size < 2) empty else FeatureCollection.fromFeatures(listOf(Feature.fromGeometry(line(pts)))))
    }

    fun setCar(p: LatLon?, bearing: Double) {
        carAt = p; carBearing = bearing; project()
    }

    /** Recorded track: runs colored by own speed, start ring and finish pin. */
    fun showTrack(runs: List<Pair<List<LatLon>, Flow>>?) {
        if (runs.isNullOrEmpty()) { track.setGeoJson(empty); trackStart.setGeoJson(empty); return }
        pinAt = runs.last().first.last()
        track.setGeoJson(FeatureCollection.fromFeatures(runs.filter { it.first.size >= 2 }.map { (pts, f) ->
            Feature.fromGeometry(line(pts)).also { it.addStringProperty("c", flowColor(f)) }
        }))
        trackStart.setGeoJson(Feature.fromGeometry(ll(runs.first().first.first())))
        project()
    }

    fun fit(pts: List<LatLon>, top: Int, bottom: Int, side: Int = 40, durationMs: Int = 800) {
        if (pts.size < 2) { pts.firstOrNull()?.let { center(it, 14.0, durationMs) }; return }
        val b = LatLngBounds.Builder().includes(pts.map { LatLng(it.lat, it.lon) }).build()
        val d = density
        map.animateCamera(CameraUpdateFactory.newLatLngBounds(b, (side * d).toInt(), (top * d).toInt(), (side * d).toInt(), (bottom * d).toInt()), durationMs)
    }

    fun center(p: LatLon, zoom: Double, durationMs: Int = 800) {
        val cp = CameraPosition.Builder().target(LatLng(p.lat, p.lon)).zoom(zoom).tilt(0.0).bearing(0.0)
            .padding(0.0, 0.0, 0.0, 0.0).build()
        map.animateCamera(CameraUpdateFactory.newCameraPosition(cp), durationMs)
    }

    /** Heading-up follow camera without tilt, as in the mockup (zoom + rotate); the car sits a little below the middle. */
    /** Test switches (see AppVm.debug) to isolate camera problems on the emulator. */
    var debug: Set<String> = emptySet()
        set(v) {
            field = v
            v.filter { it.startsWith("hide-") }.forEach { style.getLayer(it.removePrefix("hide-"))?.setProperties(visibility(Property.NONE)) }
        }

    fun follow(p: LatLon, bearing: Double, durationMs: Int, fly: Boolean) {
        val d = density.toDouble()
        val b = CameraPosition.Builder().target(LatLng(p.lat, p.lon))
            .zoom(if ("cam-z15" in debug) 15.0 else 17.0).tilt(0.0)
            .bearing(if ("cam-nobearing" in debug) 0.0 else bearing)
        if ("cam-nopad" !in debug) b.padding(0.0, 260 * d, 0.0, 140 * d)
        val cp = b.build()
        if (durationMs <= 0) map.moveCamera(CameraUpdateFactory.newCameraPosition(cp))
        else if (fly || "cam-noease" in debug) map.animateCamera(CameraUpdateFactory.newCameraPosition(cp), durationMs)
        else map.easeCamera(CameraUpdateFactory.newCameraPosition(cp), durationMs, false)
    }
}

/** Screen positions (px) of the car and the destination pin for the Compose overlay. */
data class Marks(val car: Offset? = null, val carRot: Float = 0f, val pin: Offset? = null)

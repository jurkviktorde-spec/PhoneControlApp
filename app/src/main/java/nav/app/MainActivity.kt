package nav.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import nav.app.ui.ArrivedScreen
import nav.app.ui.Blobs
import nav.app.ui.NavScreen
import nav.app.ui.PreviewScreen
import nav.app.ui.ReviewScreen
import nav.app.ui.SearchScreen
import nav.app.ui.SettingsScreen
import nav.core.LatLon
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

class MainActivity : ComponentActivity() {
    private var vmRef: AppVm? = null

    private val askLocation = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.any { it }) vmRef?.startLocation()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        setContent {
            val vm: AppVm = viewModel()
            vmRef = vm
            LaunchedEffect(Unit) {
                val granted = ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                if (granted) vm.startLocation()
                else askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }
            // Keep the screen on while driving.
            LaunchedEffect(vm.screen) {
                if (vm.screen == Screen.NAV) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            App(vm)
        }
        handleTestIntent(intent)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleTestIntent(intent)
    }

    /**
     * Test hooks for the emulator screenshot run (adb shell am start ... --es dest "lat,lon,Title" etc.).
     * They only drive the same public actions the buttons call.
     */
    private fun handleTestIntent(i: android.content.Intent?) {
        val ex = i?.extras ?: return
        window.decorView.post {
            val vm = vmRef ?: return@post
            ex.getString("dbg")?.let { vm.debug = it.split(",").toSet() }
            ex.getString("q")?.let { vm.onQuery(it) }
            ex.getString("dest")?.split(",", limit = 3)?.takeIf { it.size == 3 }?.let { (la, lo, t) ->
                vm.choose(nav.core.Place(t, "", LatLon(la.toDouble(), lo.toDouble())))
            }
            if (ex.getBoolean("sim", false)) vm.startNav(simulate = true)
            if (ex.containsKey("mult")) vm.simMult = ex.getInt("mult")
            if (ex.getBoolean("jam", false)) vm.addJam()
            when (ex.getString("screen")) {
                "review" -> vm.openReview()
                "settings" -> vm.screen = Screen.SETTINGS
                "search" -> vm.goSearch()
            }
        }
    }
}

@Composable
fun App(vm: AppVm) {
    BackHandler(vm.screen != Screen.SEARCH || vm.pickMode != PickMode.NONE || vm.query.isNotEmpty()) {
        when (vm.screen) {
            Screen.SEARCH -> { vm.onQuery(""); vm.pickMode = PickMode.NONE }
            Screen.NAV -> vm.endNav()
            else -> vm.goSearch()
        }
    }
    Box(Modifier.fillMaxSize()) {
        MapLayer(vm)
        // Ring Recovery glow over the dark map; it only draws, so touches go through to the map.
        Blobs(overMap = true)
        when (vm.screen) {
            Screen.SEARCH -> SearchScreen(vm)
            Screen.PREVIEW -> PreviewScreen(vm)
            Screen.NAV -> NavScreen(vm)
            Screen.ARRIVED -> ArrivedScreen(vm)
            Screen.REVIEW -> ReviewScreen(vm)
            Screen.SETTINGS -> SettingsScreen(vm)
        }
    }
}

@Composable
private fun MapLayer(vm: AppVm) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val density = LocalDensity.current.density
    var ctl by remember { mutableStateOf<MapCtl?>(null) }
    var mapRef by remember { mutableStateOf<MapLibreMap?>(null) }
    val mapView = remember {
        val start = vm.here ?: LatLon(55.751, 37.618)
        val opts = MapLibreMapOptions.createFromAttributes(ctx)
            // Default SurfaceView renderer: the translucent TextureView path crashed in the GL driver
            // when navigation tilted the camera. The blobs are drawn over the map instead (see App()).
            .camera(CameraPosition.Builder().target(LatLng(start.lat, start.lon)).zoom(if (vm.here != null) 15.0 else 11.0).build())
            .logoEnabled(false)
            // Attribution (OSM, OpenFreeMap, traffic providers) is shown in Settings; the "i" button overlapped the cards.
            .attributionEnabled(false)
            .compassEnabled(false)
        MapView(ctx, opts).apply {
            onCreate(null)
            getMapAsync { map ->
                mapRef = map
                val json = ctx.assets.open("map_style.json").bufferedReader().use { it.readText() }
                map.setStyle(Style.Builder().fromJson(json)) { style ->
                    ctl = MapCtl(map, style, density)
                }
                map.addOnCameraMoveStartedListener { reason ->
                    if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) vm.following = false
                }
                // Keep the Compose car/pin exactly on the rendered frame.
                addOnDidFinishRenderingFrameListener { _, _, _ -> ctl?.project() }
                map.addOnCameraIdleListener {
                    map.cameraPosition.target?.let { vm.mapCenter = LatLon(it.latitude, it.longitude) }
                }
            }
        }
    }

    // MapView lifecycle.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> {}
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs); ctl?.dispose(); mapView.onDestroy() }
    }
    AndroidView({ mapView }, Modifier.fillMaxSize())

    val c = ctl ?: return
    MapMarks(c)

    LaunchedEffect(c, vm.debug) { c.halo("nohalo" !in vm.debug); c.debug = vm.debug }
    LaunchedEffect(c, vm.trafficOn, vm.tomtomKey, vm.hereKey, vm.mapboxKey) { c.setTraffic(vm.tomtomKey, vm.hereKey, vm.mapboxKey, vm.trafficOn) }

    // Routes per screen.
    LaunchedEffect(c, vm.screen, vm.routes, vm.sel, vm.route, vm.trafficOn) {
        when (vm.screen) {
            Screen.PREVIEW -> {
                val main = vm.routes.getOrNull(vm.sel)
                c.showRoutes(main, vm.routes.filterIndexed { i, _ -> i != vm.sel }, vm.trafficOn)
                c.showTrack(null); c.setPassed(emptyList())
                if (main != null) c.fit(main.line.pts + vm.routes.flatMap { it.line.pts }, top = 150, bottom = 400)
            }
            Screen.NAV, Screen.ARRIVED -> { c.showRoutes(vm.route, emptyList(), vm.trafficOn); c.showTrack(null) }
            Screen.REVIEW -> {
                c.showRoutes(null, emptyList(), false); c.setPassed(emptyList())
                val t = vm.review
                if (t != null) {
                    val st = nav.core.TripStats(t)
                    val runs = st.runs.map { (rg, f) -> rg.map { LatLon(t.samples[it].lat, t.samples[it].lon) } to f }
                    c.showTrack(runs)
                    val h = mapView.height / density
                    c.fit(t.samples.map { LatLon(it.lat, it.lon) }, top = 80, bottom = (h * 0.55f).toInt() + 10)
                }
            }
            else -> { c.showRoutes(null, emptyList(), false); c.showTrack(null); c.setPassed(emptyList()) }
        }
    }

    // Arrival overview.
    LaunchedEffect(c, vm.screen) {
        if (vm.screen == Screen.ARRIVED) vm.route?.let { c.fit(vm.trail + it.line.pts.takeLast(2), top = 120, bottom = 360) }
        if (vm.screen == Screen.SEARCH) vm.here?.let { c.center(it, 15.0) }
    }

    // First known position on the search screen: move there once, at city-street zoom like the mockup.
    var centeredOnFix by remember { mutableStateOf(false) }
    val known = vm.here != null
    LaunchedEffect(c, known, vm.hasFix) {
        if (known && !centeredOnFix && vm.screen == Screen.SEARCH) { centeredOnFix = vm.hasFix; vm.here?.let { c.center(it, 15.0) } }
    }

    // Car marker.
    val carPos: LatLon? = when (vm.screen) {
        Screen.NAV, Screen.ARRIVED -> vm.pos
        Screen.REVIEW -> vm.review?.samples?.getOrNull(vm.ridx)?.let { LatLon(it.lat, it.lon) }
        else -> vm.here
    }
    val carBearing = when (vm.screen) {
        Screen.NAV, Screen.ARRIVED -> vm.heading
        Screen.REVIEW -> vm.review?.samples?.let { s ->
            val i = vm.ridx.coerceIn(0, s.lastIndex)
            val a = s[maxOf(0, i - 1)]; val b = s[minOf(s.lastIndex, i + 1)]
            nav.core.Geo.bearing(LatLon(a.lat, a.lon), LatLon(b.lat, b.lon))
        } ?: 0.0
        else -> vm.gpsBearing ?: 0.0
    }
    LaunchedEffect(c, carPos, carBearing) { c.setCar(if ("nocar" in vm.debug) null else carPos, carBearing) }
    // Passed part dimmed behind the car, the colored route only ahead of it (as in the mockup).
    LaunchedEffect(c, vm.mapRev, vm.screen) {
        if (vm.screen == Screen.NAV || vm.screen == Screen.ARRIVED) {
            c.setPassed(vm.trail.toList())
            if (vm.screen == Screen.NAV) c.showRoutes(vm.route, emptyList(), vm.trafficOn, vm.s)
        }
    }

    // Follow camera: fly in to the arrow, then heading-up follow.
    LaunchedEffect(c, vm.camPhase, vm.following) {
        if (vm.screen != Screen.NAV || "nocam" in vm.debug) return@LaunchedEffect
        val p = vm.pos ?: return@LaunchedEffect
        if (vm.camPhase == 1) c.follow(p, vm.heading, 1600, fly = true)
        if (vm.camPhase == 2 && vm.following) c.follow(p, vm.heading, 600, fly = true)
    }
    LaunchedEffect(c, vm.pos, vm.heading) {
        if (vm.screen == Screen.NAV && vm.camPhase == 2 && vm.following && "nocam" !in vm.debug) {
            vm.pos?.let { c.follow(it, vm.heading, if (!vm.simMode) 1000 else if (vm.simMult >= 5) 0 else 260, fly = false) }
        }
    }
}

/** Car (mint disc with arrow and pulsing halo) and amber teardrop pin from the mockup, drawn over the map. */
@Composable
private fun MapMarks(c: MapCtl) {
    val m = c.marks
    val tr = androidx.compose.animation.core.rememberInfiniteTransition(label = "halo")
    val ph by tr.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(
        androidx.compose.animation.core.tween(1800, easing = androidx.compose.animation.core.LinearEasing)), label = "ph")
    val mint = androidx.compose.ui.graphics.Color(0xFF7EE3CF)
    val amber = androidx.compose.ui.graphics.Color(0xFFF2B36B)
    val bg = androidx.compose.ui.graphics.Color(0xFF0A0F1E)
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        val d = density
        m.pin?.let { p ->
            translate(p.x, p.y) {
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(0f, 0f)
                    cubicTo(-4 * d, -10 * d, -13 * d, -14 * d, -13 * d, -24 * d)
                    arcTo(androidx.compose.ui.geometry.Rect(-13 * d, -37 * d, 13 * d, -11 * d), 180f, 180f, false)
                    cubicTo(13 * d, -14 * d, 4 * d, -10 * d, 0f, 0f)
                    close()
                }
                drawPath(path, amber)
                drawCircle(bg, 5 * d, androidx.compose.ui.geometry.Offset(0f, -24 * d))
            }
        }
        m.car?.let { p ->
            if (c.haloOn) {
                val e = 1 - (1 - ph) * (1 - ph)
                drawCircle(mint.copy(alpha = 0.7f * (1 - e)), 18 * d * (0.6f + e), p)
            }
            drawCircle(mint, 13 * d, p)
            drawCircle(bg, 13 * d, p, style = androidx.compose.ui.graphics.drawscope.Stroke(3 * d))
            rotate(m.carRot, p) {
                val a = androidx.compose.ui.graphics.Path().apply {
                    moveTo(p.x, p.y - 7 * d); lineTo(p.x + 5 * d, p.y + 5 * d); lineTo(p.x, p.y + 2 * d); lineTo(p.x - 5 * d, p.y + 5 * d); close()
                }
                drawPath(a, bg)
            }
        }
    }
}

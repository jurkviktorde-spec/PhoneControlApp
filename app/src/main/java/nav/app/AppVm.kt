package nav.app

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nav.core.Eta
import nav.core.Fallback
import nav.core.Fusion
import nav.core.Here
import nav.core.Mapbox
import nav.core.Flow
import nav.core.Geo
import nav.core.LatLon
import nav.core.Place
import nav.core.Route
import nav.core.Sample
import nav.core.Simulator
import nav.core.TomTom
import nav.core.Trip
import kotlin.math.roundToInt

enum class Screen { SEARCH, PREVIEW, NAV, ARRIVED, REVIEW, SETTINGS }
enum class PickMode { NONE, HOME, WORK }

class AppVm(app: Application) : AndroidViewModel(app) {
    val store = Store(app)

    // ---- general ----
    var screen by mutableStateOf(Screen.SEARCH)
    var here by mutableStateOf(store.lastPos)
    var hasFix by mutableStateOf(false)
    var gpsKmh by mutableStateOf(0.0)
    var gpsBearing by mutableStateOf<Double?>(null)
    var trafficOn by mutableStateOf(store.trafficOn)
    var tomtomKey by mutableStateOf(store.tomtomKey.ifBlank { BuildConfig.TOMTOM_KEY })
    var hereKey by mutableStateOf(store.hereKey)
    var mapboxKey by mutableStateOf(store.mapboxKey)
    /** True when at least one live traffic source has a key. */
    val hasKey get() = tomtomKey.isNotBlank() || hereKey.isNotBlank() || mapboxKey.isNotBlank()
    /** Live sources with keys, in priority order for route geometry. */
    val liveSources: List<String> get() = buildList {
        if (tomtomKey.isNotBlank()) add("TomTom")
        if (hereKey.isNotBlank()) add("HERE")
        if (mapboxKey.isNotBlank()) add("Mapbox")
    }
    /** Map center, used as the start when there is no GPS fix (handy for the simulator). */
    var mapCenter: LatLon? = null
    /** Bumped whenever map data changes in a way that snapshot reads can't see (lists we mutate). */
    var mapRev by mutableIntStateOf(0)

    // ---- search ----
    var query by mutableStateOf("")
    var results by mutableStateOf<List<Place>>(emptyList())
    var searching by mutableStateOf(false)
    var searchError by mutableStateOf<String?>(null)
    var pickMode by mutableStateOf(PickMode.NONE)
    var showFavs by mutableStateOf(false)
    var home by mutableStateOf(store.home)
    var work by mutableStateOf(store.work)
    var favorites by mutableStateOf(store.favorites)
    var recents by mutableStateOf(store.recents)
    private var searchJob: Job? = null

    // ---- route preview ----
    var dest by mutableStateOf<Place?>(null)
    var routes by mutableStateOf<List<Route>>(emptyList())
    var sel by mutableIntStateOf(0)
    var routing by mutableStateOf(false)
    var routeError by mutableStateOf<String?>(null)

    /** Switches for the emulator test run to isolate map features ("nocam", "nohalo", "nocar", "nopassed"). */
    var debug by mutableStateOf(emptySet<String>())

    // ---- navigation ----
    var simMode by mutableStateOf(false)
    var simMult by mutableIntStateOf(1)
    var route by mutableStateOf<Route?>(null)
    var s by mutableStateOf(0.0)            // meters along the active route
    var vKmh by mutableStateOf(0.0)
    var heading by mutableStateOf(0.0)
    var simWhy by mutableStateOf("")
    var simWhySub by mutableStateOf("")
    var pos by mutableStateOf<LatLon?>(null)
    var limitKmh by mutableStateOf<Double?>(null)
    var traveled by mutableStateOf(0.0)     // meters driven on earlier versions of the route
    var elapsed by mutableStateOf(0.0)      // trip clock, seconds (runs faster in a sped-up simulation)
    var toast by mutableStateOf<String?>(null)
    var recOn by mutableStateOf(true)
    var camPhase by mutableIntStateOf(0)    // 0 overview, 1 flying in, 2 following
    var following by mutableStateOf(true)
    var trafficAt by mutableStateOf(0L)
    var rerouting by mutableStateOf(false)
    val trail = ArrayList<LatLon>()
    private val samples = ArrayList<Sample>()
    private var startEpoch = 0L
    private var freeSec = 0.0
    private val sim = Simulator()
    private val navJobs = ArrayList<Job>()
    private var toastJob: Job? = null
    private var offCount = 0
    private var lastReroute = 0L
    private var lastSampleT = -1.0

    // ---- arrival and review ----
    var lastTrip by mutableStateOf<Trip?>(null)
    var justSaved by mutableStateOf(false)
    var arrivedMin by mutableIntStateOf(0)
    var arrivedAvg by mutableIntStateOf(0)
    var review by mutableStateOf<Trip?>(null)
    var ridx by mutableIntStateOf(0)
    var playing by mutableStateOf(false)
    private var playJob: Job? = null

    init {
        viewModelScope.launch { lastTrip = withContext(Dispatchers.IO) { store.lastTrip() } }
    }

    // ================= location =================

    private val lm = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private var listening = false
    private val listener = LocationListener { onLocation(it) }

    @SuppressLint("MissingPermission")
    fun startLocation() {
        if (listening) return
        listening = true
        runCatching {
            lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let { onLocation(it, initial = true) }
                ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)?.let { onLocation(it, initial = true) }
        }
        runCatching { lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper()) }
        runCatching { lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 3000L, 0f, listener, Looper.getMainLooper()) }
    }

    override fun onCleared() {
        runCatching { lm.removeUpdates(listener) }
    }

    private var lastGpsFix: Location? = null

    private fun onLocation(l: Location, initial: Boolean = false) {
        // Prefer GPS fixes; ignore network fixes once GPS is flowing.
        if (l.provider == LocationManager.NETWORK_PROVIDER && lastGpsFix != null &&
            SystemClock.elapsedRealtime() - (lastGpsFix!!.elapsedRealtimeNanos / 1_000_000) < 10_000) return
        if (l.provider == LocationManager.GPS_PROVIDER) lastGpsFix = l
        val p = LatLon(l.latitude, l.longitude)
        here = p
        if (!initial) hasFix = true
        store.lastPos = p
        gpsKmh = if (l.hasSpeed()) l.speed * 3.6 else 0.0
        gpsBearing = if (l.hasBearing() && gpsKmh > 5) l.bearing.toDouble() else null
        if (screen == Screen.NAV && !simMode && !initial) navOnFix(p)
    }

    // ================= search =================

    fun onQuery(q: String) {
        query = q
        searchJob?.cancel()
        if (q.isBlank()) { results = emptyList(); searchError = null; searching = false; return }
        searchJob = viewModelScope.launch {
            delay(350)
            searching = true
            val near = here ?: mapCenter
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    when {
                        tomtomKey.isNotBlank() -> TomTom.search(tomtomKey, q, near)
                        hereKey.isNotBlank() -> Here.search(hereKey, q, near)
                        else -> Fallback.search(q, near)
                    }
                }.recoverCatching { if (hasKey) Fallback.search(q, near) else throw it }
            }
            searching = false
            r.onSuccess { results = it; searchError = if (it.isEmpty()) "Ничего не нашлось" else null }
                .onFailure { results = emptyList(); searchError = "Поиск недоступен: проверьте интернет" }
        }
    }

    fun distanceTo(p: Place): String? = (here ?: mapCenter)?.let { nav.core.Texts.dist(Geo.dist(it, p.pos)) }

    fun pickHome() { home?.let { choose(it) } ?: run { pickMode = PickMode.HOME; showFavs = false } }
    fun pickWork() { work?.let { choose(it) } ?: run { pickMode = PickMode.WORK; showFavs = false } }
    fun startPicking(m: PickMode) { pickMode = m; showFavs = false; if (screen != Screen.SEARCH) screen = Screen.SEARCH }
    fun toggleFavs() { showFavs = !showFavs; pickMode = PickMode.NONE }

    fun choose(pl: Place) {
        when (pickMode) {
            PickMode.HOME -> { store.home = pl; home = pl; pickMode = PickMode.NONE; clearSearch(); return }
            PickMode.WORK -> { store.work = pl; work = pl; pickMode = PickMode.NONE; clearSearch(); return }
            PickMode.NONE -> {}
        }
        store.addRecent(pl); recents = store.recents
        dest = pl
        clearSearch()
        screen = Screen.PREVIEW
        loadRoutes()
    }

    private fun clearSearch() { query = ""; results = emptyList(); searchError = null }

    fun isFavorite(p: Place?) = p != null && favorites.any { it.pos == p.pos }
    fun toggleFavorite() {
        val d = dest ?: return
        favorites = if (isFavorite(d)) favorites.filterNot { it.pos == d.pos } else listOf(d) + favorites
        store.favorites = favorites
    }

    fun toggleTraffic() { trafficOn = !trafficOn; store.trafficOn = trafficOn }

    fun saveKeys(tomtom: String, here: String, mapbox: String) {
        store.tomtomKey = tomtom; store.hereKey = here; store.mapboxKey = mapbox
        tomtomKey = tomtom.trim().ifBlank { BuildConfig.TOMTOM_KEY }
        hereKey = here.trim(); mapboxKey = mapbox.trim()
        TomTom.speedLimitSections = true
    }

    // ================= routes =================

    /**
     * Asks every traffic source with a key at once, takes route geometry from the first that answered
     * (TomTom, then HERE, then Mapbox) and fuses all sources' speeds along each route.
     * Without any key, or if all fail, falls back to OSRM with demo traffic.
     */
    private suspend fun fetchRoutes(from: LatLon, to: LatLon, bearing: Double?): Result<List<Route>> = withContext(Dispatchers.IO) {
        val tt = tomtomKey; val hk = hereKey; val mk = mapboxKey
        val jobs = buildList {
            if (tt.isNotBlank()) add("tomtom" to async { runCatching { TomTom.routes(tt, from, to, bearing) } })
            if (hk.isNotBlank()) add("here" to async { runCatching { Here.routes(hk, from, to) } })
            if (mk.isNotBlank()) add("mapbox" to async { runCatching { Mapbox.routes(mk, from, to) } })
        }
        val got = jobs.map { (name, d) -> name to d.await() }
        val failed = got.filter { it.second.isFailure }.map { it.first }
        val ok = got.mapNotNull { (n, r) -> r.getOrNull()?.takeIf { it.isNotEmpty() }?.let { n to it } }
        if (ok.isEmpty()) {
            return@withContext runCatching { Fallback.routes(from, to) }.onSuccess {
                if (jobs.isNotEmpty()) lastProviderError = "все источники пробок недоступны"
            }
        }
        lastProviderError = if (failed.isNotEmpty()) "не ответили: " + failed.joinToString { pretty(it) } else null
        val primary = ok.first().second
        val others = ok.drop(1).toMap()
        Result.success(primary.map { Fusion.fuse(it, others) })
    }
    private var lastProviderError: String? = null

    /** Short human-readable reason, so a failure on the phone says what actually went wrong. */
    fun describe(e: Throwable): String = when (e) {
        is java.net.UnknownHostException -> "нет интернета или DNS (${e.message})"
        is java.net.SocketTimeoutException -> "сервер не ответил вовремя"
        is nav.core.HttpException -> "сервер ответил ошибкой ${e.code}: ${e.message?.take(140)}"
        else -> "${e.javaClass.simpleName}: ${e.message?.take(160)}"
    }

    fun pretty(source: String) = when (source) { "tomtom" -> "TomTom"; "here" -> "HERE"; "mapbox" -> "Mapbox"; else -> "демо" }
    fun loadRoutes() {
        val to = dest?.pos ?: return
        val from = here ?: mapCenter ?: return run { routeError = "Нет местоположения: включите геолокацию" }
        routing = true; routeError = null; routes = emptyList(); sel = 0
        viewModelScope.launch {
            lastProviderError = null
            fetchRoutes(from, to, gpsBearing).onSuccess {
                routes = it
                sel = fastestIndex()
                routeError = when {
                    it.isEmpty() -> "Маршрут не найден"
                    lastProviderError != null -> "Пробки: ${lastProviderError}"
                    else -> null
                }
            }.onFailure { e -> routeError = "Не удалось построить маршрут: " + describe(e) }
            routing = false
        }
    }

    /** Minutes for a route card, like the mockup: with traffic, and the traffic delay. */
    fun minutes(r: Route) = (r.travelSec / 60).roundToInt()
    fun delayMin(r: Route) = (r.delaySec / 60).roundToInt()
    fun fastestIndex() = routes.indices.minByOrNull { routes[it].travelSec } ?: 0

    // ================= navigation =================

    fun startNav(simulate: Boolean) {
        val r = routes.getOrNull(sel) ?: return
        stopNav()
        simMode = simulate
        route = r
        s = 0.0; vKmh = 0.0; traveled = 0.0; elapsed = 0.0; toast = null
        recOn = store.recordByDefault; justSaved = false
        heading = r.line.bearingAt(0.0)
        pos = r.line.pointAt(0.0)
        limitKmh = r.limitAt(0.0)
        trail.clear(); samples.clear(); lastSampleT = -1.0
        startEpoch = System.currentTimeMillis()
        freeSec = r.noTrafficSec
        trafficAt = System.currentTimeMillis()
        offCount = 0
        sim.reset()
        following = true
        screen = Screen.NAV
        // Camera: zoom into the arrow first, then follow heading-up.
        camPhase = 0
        navJobs += viewModelScope.launch { delay(450); camPhase = 1; delay(1750); camPhase = 2 }
        if (simulate) navJobs += viewModelScope.launch { simLoop() }
        else navJobs += viewModelScope.launch { gpsClock() }
        if (hasKey) navJobs += viewModelScope.launch {
            while (isActive) { delay(120_000); refreshTraffic() }
        }
        record()
    }

    private suspend fun simLoop() {
        val dtReal = 0.25
        while (kotlin.coroutines.coroutineContext.isActive) {
            delay((dtReal * 1000).toLong())
            val r = route ?: return
            val dt = dtReal * simMult
            val arrived = sim.step(r, dt)
            s = sim.s; vKmh = sim.vKmh; limitKmh = sim.limitAt(r, s)
            simWhy = sim.why; simWhySub = sim.whySub
            elapsed += dt
            pos = r.line.pointAt(s)
            heading = smoothHeading(heading, r.line.bearingAt(s, 20.0), if (simMult >= 5) 0.7 else 0.3)
            record()
            if (arrived) { arrive(); return }
        }
    }

    /** In GPS mode the trip clock runs on wall time; fixes arrive in [navOnFix]. */
    private suspend fun gpsClock() {
        val t0 = SystemClock.elapsedRealtime()
        while (kotlin.coroutines.coroutineContext.isActive) {
            delay(1000)
            elapsed = (SystemClock.elapsedRealtime() - t0) / 1000.0
            if (!hasFix) record()
        }
    }

    private fun smoothHeading(cur: Double, target: Double, k: Double = 0.3) =
        (cur + Geo.angleDiff(cur, target) * k + 360) % 360

    private fun navOnFix(p: LatLon) {
        val r = route ?: return
        val pr = r.line.project(p, (s - 80).coerceAtLeast(0.0), s + 600)
        vKmh = gpsKmh
        if (pr.offset > 45) {
            offCount++
            pos = p
            if (offCount >= 3 && SystemClock.elapsedRealtime() - lastReroute > 15_000) reroute(p)
        } else {
            offCount = 0
            s = pr.d
            pos = pr.point
        }
        heading = gpsBearing ?: r.line.bearingAt(s, 20.0)
        limitKmh = sim.limitAt(r, s)
        record()
        if (r.length - s < 30) arrive()
    }

    private fun reroute(from: LatLon) {
        val to = dest?.pos ?: return
        lastReroute = SystemClock.elapsedRealtime()
        rerouting = true
        viewModelScope.launch {
            fetchRoutes(from, to, gpsBearing ?: heading).onSuccess { list ->
                list.firstOrNull()?.let { nr -> traveled += s; s = 0.0; sim.rebase(); route = nr; offCount = 0; showToast("Маршрут перестроен") }
            }
            rerouting = false
        }
    }

    /** Pulls live traffic for the rest of the way and tells the driver when it changed the arrival time. */
    private suspend fun refreshTraffic() {
        val r = route ?: return
        val to = dest?.pos ?: return
        val from = pos ?: return
        val oldEta = Eta.remainingSec(r, s, vKmh)
        val res = fetchRoutes(from, to, heading).getOrNull()?.firstOrNull() ?: return
        if (route !== r || screen != Screen.NAV) return
        val newEta = Eta.remainingSec(res, 0.0, vKmh)
        traveled += s; s = 0.0; sim.rebase(); route = res
        trafficAt = System.currentTimeMillis()
        val diff = ((newEta - oldEta) / 60).roundToInt()
        if (diff >= 1) {
            val jam = res.jamAhead(0.0)
            val where = jam?.let { res.streetAt(it.from) }.orEmpty()
            showToast(if (where.isNotBlank()) "Затор на $where: +$diff мин. Прибытие пересчитано" else "Пробка впереди: +$diff мин. Прибытие пересчитано")
        } else if (diff <= -2) showToast("Пробка рассосалась: −${-diff} мин")
    }

    /** Simulator button from the mockup: put a jam right after the next turn. */
    fun addJam() {
        val r = route ?: return
        val eta = Eta.remainingSec(r, s, vKmh)
        val m = r.nextManeuver(s)
        val from = if (m.at < r.length - 100) m.at + 20 else s + 150
        val to = minOf(r.length - 30, from + 700)
        if (to <= from) return
        val nr = r.withJam(from, to)
        route = nr
        val diff = ((Eta.remainingSec(nr, s, vKmh) - eta) / 60).roundToInt()
        val where = nr.streetAt(from + 1)
        showToast(if (diff > 0 && where.isNotBlank()) "Затор на $where: +$diff мин. Прибытие пересчитано" else "Затор впереди. Прибытие пересчитано")
    }

    fun showToast(t: String) {
        toast = t
        toastJob?.cancel()
        toastJob = viewModelScope.launch { delay(5000); toast = null }
    }

    private fun record() {
        val p = pos ?: return
        if (trail.isEmpty() || Geo.dist(trail.last(), p) > 3) { trail.add(p); mapRev++ }
        if (!recOn) return
        val step = if (simMode) 1.0 * simMult.coerceAtMost(2) else 1.0
        if (lastSampleT >= 0 && elapsed - lastSampleT < step) return
        lastSampleT = elapsed
        val r = route ?: return
        samples.add(Sample(elapsed, p.lat, p.lon, vKmh, elapsed + Eta.remainingSec(r, s, vKmh)))
    }

    fun toggleRec() { recOn = !recOn }

    /** Clock time for "прибытие": trip clock now plus the remaining time. */
    fun clockNow(): Long = startEpoch + (elapsed * 1000).toLong()

    private fun finishTrip(): Trip? {
        val ok = recOn && elapsed >= 60 && samples.size >= 3
        if (!ok) return null
        val last = samples.last()
        if (screen == Screen.ARRIVED || route?.let { it.length - s < 30 } == true) {
            samples[samples.lastIndex] = last.copy(v = 0.0, arr = elapsed)
        }
        val t = Trip(startEpoch, dest?.title.orEmpty(), route?.viaName.orEmpty(), traveled + s, freeSec, simMode, Trip.thin(samples.toList()))
        viewModelScope.launch(Dispatchers.IO) { store.saveTrip(t) }
        lastTrip = t
        return t
    }

    private fun arrive() {
        stopJobs()
        vKmh = 0.0
        val t = finishTrip()
        justSaved = t != null
        arrivedMin = (elapsed / 60).roundToInt()
        arrivedAvg = if (elapsed > 0) ((traveled + s) / 1000 / (elapsed / 3600)).roundToInt() else 0
        camPhase = 0
        screen = Screen.ARRIVED
    }

    private fun stopJobs() { navJobs.forEach { it.cancel() }; navJobs.clear() }

    private fun stopNav() { stopJobs(); camPhase = 0 }

    fun endNav() {
        if (screen == Screen.NAV) { stopJobs(); finishTrip() }
        goSearch()
    }

    fun goSearch() {
        stopNav()
        playJob?.cancel(); playing = false
        route = null; routes = emptyList(); pos = null; trail.clear(); mapRev++
        screen = Screen.SEARCH
    }

    fun backToPreview() { screen = Screen.PREVIEW }

    // ================= review =================

    fun openReview() {
        val t = lastTrip ?: return
        stopNav()
        review = t; ridx = 0
        screen = Screen.REVIEW
        play(true)
    }

    fun play(on: Boolean) {
        val t = review ?: return
        playJob?.cancel()
        playing = on
        if (!on) return
        if (ridx >= t.samples.lastIndex) ridx = 0
        playJob = viewModelScope.launch {
            val n = t.samples.size
            val stepN = maxOf(1, n / 120)
            while (isActive && ridx < n - 1) { delay(250); ridx = minOf(n - 1, ridx + stepN) }
            playing = false
        }
    }

    fun scrub(i: Int) { playJob?.cancel(); playing = false; ridx = i }

    fun reviewFlow(v: Double) = Flow.ofSpeed(v)
}

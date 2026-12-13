package nav.app

import android.content.Context
import nav.core.LatLon
import nav.core.Place
import nav.core.Trip
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Small local storage: settings and places in SharedPreferences, trips as JSON files. */
class Store(ctx: Context) {
    private val p = ctx.getSharedPreferences("nav", Context.MODE_PRIVATE)
    private val tripsDir = File(ctx.filesDir, "trips").apply { mkdirs() }

    var tomtomKey: String
        get() = p.getString("tomtom", "") ?: ""
        set(v) = p.edit().putString("tomtom", v.trim()).apply()

    var hereKey: String
        get() = p.getString("here", "") ?: ""
        set(v) = p.edit().putString("here", v.trim()).apply()

    var mapboxKey: String
        get() = p.getString("mapbox", "") ?: ""
        set(v) = p.edit().putString("mapbox", v.trim()).apply()

    var trafficOn: Boolean
        get() = p.getBoolean("traffic", true)
        set(v) = p.edit().putBoolean("traffic", v).apply()

    var recordByDefault: Boolean
        get() = p.getBoolean("rec", true)
        set(v) = p.edit().putBoolean("rec", v).apply()

    var lastPos: LatLon?
        get() = if (p.contains("lat")) LatLon(p.getFloat("lat", 0f).toDouble(), p.getFloat("lon", 0f).toDouble()) else null
        set(v) { if (v != null) p.edit().putFloat("lat", v.lat.toFloat()).putFloat("lon", v.lon.toFloat()).apply() }

    private fun place(key: String): Place? = p.getString(key, null)?.let { runCatching { Place.fromJson(JSONObject(it)) }.getOrNull() }
    private fun setPlace(key: String, v: Place?) = p.edit().apply { if (v == null) remove(key) else putString(key, v.toJson().toString()) }.apply()
    private fun list(key: String): List<Place> = p.getString(key, null)?.let { s ->
        runCatching { JSONArray(s).let { a -> (0 until a.length()).map { Place.fromJson(a.getJSONObject(it)) } } }.getOrNull()
    } ?: emptyList()
    private fun setList(key: String, v: List<Place>) =
        p.edit().putString(key, JSONArray().also { a -> v.forEach { a.put(it.toJson()) } }.toString()).apply()

    var home: Place? get() = place("home"); set(v) = setPlace("home", v)
    var work: Place? get() = place("work"); set(v) = setPlace("work", v)
    var favorites: List<Place> get() = list("favs"); set(v) = setList("favs", v)
    var recents: List<Place> get() = list("recents"); set(v) = setList("recents", v)

    fun addRecent(pl: Place) {
        recents = (listOf(pl) + recents.filterNot { it.title == pl.title && it.sub == pl.sub }).take(10)
    }

    fun saveTrip(t: Trip) {
        File(tripsDir, "${t.start}.json").writeText(t.toJson().toString())
        tripsDir.listFiles()?.sortedByDescending { it.name }?.drop(30)?.forEach { it.delete() }
    }

    fun lastTrip(): Trip? = tripsDir.listFiles()?.maxByOrNull { it.name }?.let {
        runCatching { Trip.fromJson(JSONObject(it.readText())) }.getOrNull()
    }
}

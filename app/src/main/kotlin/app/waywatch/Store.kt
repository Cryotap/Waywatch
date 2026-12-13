package app.waywatch

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** A saved journey or area. `geometry` is the route line, or the area centre. */
data class Watch(
    val id: Long,
    val kind: String,
    val title: String,
    val geometry: String,
    val radius: Int,
    val enabled: Boolean,
)

class Store(context: Context) {
    companion object {
        /** Guards short read-modify-write updates. Never held across network calls. */
        val LOCK = Any()
    }

    private val p = context.getSharedPreferences("waywatch", Context.MODE_PRIVATE)

    var apiKey: String
        get() = p.getString("key", "") ?: ""
        set(v) { p.edit().putString("key", v.trim()).apply() }
    var interval: Int
        get() = p.getInt("interval", 30)
        set(v) { p.edit().putInt("interval", v).apply() }
    var fromHour: Int
        get() = p.getInt("fromHour", 6)
        set(v) { p.edit().putInt("fromHour", v).apply() }
    var toHour: Int
        get() = p.getInt("toHour", 20)
        set(v) { p.edit().putInt("toHour", v).apply() }
    var status: String
        get() = p.getString("status", "Not checked yet") ?: ""
        set(v) { p.edit().putString("status", v).apply() }

    fun watches(): List<Watch> {
        val a = JSONArray(p.getString("watches", "[]"))
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Watch(o.getLong("id"), o.getString("kind"), o.getString("title"),
                o.getString("geometry"), o.getInt("radius"), o.getBoolean("enabled"))
        }
    }

    fun save(list: List<Watch>) {
        val a = JSONArray()
        list.forEach {
            a.put(JSONObject().put("id", it.id).put("kind", it.kind).put("title", it.title)
                .put("geometry", it.geometry).put("radius", it.radius).put("enabled", it.enabled))
        }
        p.edit().putString("watches", a.toString()).apply()
    }

    fun json(name: String): JSONArray = JSONArray(p.getString(name, "[]"))
    fun putJson(name: String, a: JSONArray) { p.edit().putString(name, a.toString()).apply() }

    /** Counts incident requests per day so the free tier is never exceeded. */
    fun takeRequest(day: String, cap: Int): Boolean {
        val used = if (p.getString("day", "") == day) p.getInt("used", 0) else 0
        if (used >= cap) return false
        p.edit().putString("day", day).putInt("used", used + 1).apply()
        return true
    }

    fun used(day: String): Int = if (p.getString("day", "") == day) p.getInt("used", 0) else 0
}

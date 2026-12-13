package app.waywatch

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** A bus number ("bus") or a street or place name ("words"). `company` is "*" for any. */
data class Watch(
    val id: Long,
    val kind: String,
    val value: String,
    val company: String,
    val enabled: Boolean,
) {
    val title: String
        get() = (if (kind == "bus") "Bus $value" else value) + (if (company == "*") "" else " ($company)")
}

class Store(context: Context) {
    companion object {
        /** Guards short read-modify-write updates. Never held across network calls. */
        val LOCK = Any()
    }

    private val p = context.getSharedPreferences("waywatch2", Context.MODE_PRIVATE)

    /** Extra updates pages, one address per line. */
    var extra: String
        get() = p.getString("extra", "") ?: ""
        set(v) { p.edit().putString("extra", v.trim()).apply() }

    fun sources(): List<Source> = Net.defaults + extra.lines().map { it.trim() }
        .filter { it.startsWith("https://") }
        .map { Source(it.removePrefix("https://").removePrefix("www.").substringBefore('/'), it) }

    var interval: Int
        get() = p.getInt("interval", 30)
        set(v) { p.edit().putInt("interval", v).apply() }
    var fromHour: Int
        get() = p.getInt("fromHour", 6)
        set(v) { p.edit().putInt("fromHour", v).apply() }
    var toHour: Int
        get() = p.getInt("toHour", 20)
        set(v) { p.edit().putInt("toHour", v).apply() }
    var health: String
        get() = p.getString("health", "") ?: ""
        set(v) { p.edit().putString("health", v).apply() }
    var status: String
        get() = p.getString("status", "Not checked yet") ?: ""
        set(v) { p.edit().putString("status", v).apply() }

    fun watches(): List<Watch> {
        val a = JSONArray(p.getString("watches", "[]"))
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Watch(o.getLong("id"), o.getString("kind"), o.getString("value"),
                o.getString("company"), o.getBoolean("enabled"))
        }
    }

    fun save(list: List<Watch>) {
        val a = JSONArray()
        list.forEach {
            a.put(JSONObject().put("id", it.id).put("kind", it.kind).put("value", it.value)
                .put("company", it.company).put("enabled", it.enabled))
        }
        p.edit().putString("watches", a.toString()).apply()
    }

    fun json(name: String): JSONArray = JSONArray(p.getString(name, "[]"))
    fun putJson(name: String, a: JSONArray) { p.edit().putString(name, a.toString()).apply() }
}

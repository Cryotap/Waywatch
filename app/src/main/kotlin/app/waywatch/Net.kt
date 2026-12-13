package app.waywatch

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class Place(val lat: Double, val lon: Double, val name: String)

class Net(private val key: String) {
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private fun get(url: String): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 20000
        try {
            val code = c.responseCode
            if (code == 401 || code == 403) throw IOException("TomTom rejected the key. Check it in Settings.")
            if (code == 429) throw IOException("The free request limit has been reached. Try again later.")
            if (code !in 200..299) throw IOException("Server error $code")
            return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        } finally {
            c.disconnect()
        }
    }

    private val postcode = Regex("^[A-Za-z]{1,2}\\d[A-Za-z\\d]?\\s*\\d[A-Za-z]{2}$")

    fun find(query: String): Place {
        val q = query.trim()
        if (postcode.matches(q)) {
            val r = try {
                get("https://api.postcodes.io/postcodes/${enc(q)}").getJSONObject("result")
            } catch (e: Exception) {
                throw IOException("I couldn't look up the postcode $q.")
            }
            return Place(r.getDouble("latitude"), r.getDouble("longitude"), r.getString("postcode"))
        }
        val results = get("https://api.tomtom.com/search/2/search/${enc(q)}.json?key=${enc(key)}&countrySet=GB&limit=1")
            .getJSONArray("results")
        if (results.length() == 0) throw IOException("I couldn't find \"$q\". Try adding the town or a postcode.")
        val r = results.getJSONObject(0)
        val pos = r.getJSONObject("position")
        val address = r.getJSONObject("address").optString("freeformAddress", q)
        val poi = r.optJSONObject("poi")?.optString("name").orEmpty()
        val name = if (poi.isEmpty()) address else "$poi, $address"
        return Place(pos.getDouble("lat"), pos.getDouble("lon"), name)
    }

    /** Driving route as "lat,lon;lat,lon". */
    fun route(a: Place, b: Place): String {
        val points = get("https://api.tomtom.com/routing/1/calculateRoute/${a.lat},${a.lon}:${b.lat},${b.lon}/json" +
            "?key=${enc(key)}&travelMode=car")
            .getJSONArray("routes").getJSONObject(0).getJSONArray("legs").getJSONObject(0).getJSONArray("points")
        val line = StringBuilder()
        for (i in 0 until points.length()) {
            val p = points.getJSONObject(i)
            if (i > 0) line.append(';')
            line.append(p.getDouble("latitude")).append(',').append(p.getDouble("longitude"))
        }
        return Core.run("simplify", line.toString())
    }

    /** Incidents in one box, as the tab separated rows the core expects. */
    fun incidents(bbox: String): List<String> {
        val fields = "{incidents{type,geometry{type,coordinates},properties{id,iconCategory,magnitudeOfDelay," +
            "events{description},from,to,delay,roadNumbers}}}"
        val list = get("https://api.tomtom.com/traffic/services/5/incidentDetails?key=${enc(key)}&bbox=$bbox" +
            "&fields=${enc(fields)}&language=en-GB&timeValidityFilter=present").getJSONArray("incidents")
        fun text(o: JSONObject, k: String) =
            if (o.isNull(k)) "" else o.optString(k).replace('\t', ' ').replace('\n', ' ')
        return (0 until list.length()).map { i ->
            val inc = list.getJSONObject(i)
            val props = inc.getJSONObject("properties")
            val geo = inc.getJSONObject("geometry")
            val coords = geo.getJSONArray("coordinates")
            val line = if (geo.getString("type") == "Point") {
                "${coords.getDouble(1)},${coords.getDouble(0)}"
            } else {
                (0 until coords.length()).joinToString(";") {
                    val c = coords.getJSONArray(it)
                    "${c.getDouble(1)},${c.getDouble(0)}"
                }
            }
            val events = props.optJSONArray("events")
            val description = if (events != null && events.length() > 0) text(events.getJSONObject(0), "description") else ""
            val roads = props.optJSONArray("roadNumbers")
            val road = if (roads != null) (0 until roads.length()).joinToString("/") { roads.getString(it) } else ""
            listOf(text(props, "id"), props.optInt("iconCategory"), props.optInt("magnitudeOfDelay"),
                props.optInt("delay"), road, text(props, "from"), text(props, "to"), description, line)
                .joinToString("\t")
        }
    }
}

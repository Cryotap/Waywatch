package app.waywatch

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class Source(val name: String, val url: String)

object Net {
    val defaults = listOf(
        Source("Go North East", "https://www.gonortheast.co.uk/service-updates"),
        Source("Stagecoach", "https://www.stagecoachbus.com/regional-service-updates/North-East"),
        Source("Arriva", "https://www.arrivabus.co.uk/disruptions"),
    )

    /** A public web page. No key, account or cookie. */
    fun page(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 20000
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) Waywatch/0.2")
        try {
            val code = c.responseCode
            if (code !in 200..299) throw IOException("error $code")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}

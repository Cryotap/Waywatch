package app.waywatch

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object Checker {
    private const val CHANNEL = "traffic"
    private const val DAILY_CAP = 75

    fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.UK).format(Date())

    private fun tiles(w: Watch): List<String> =
        Core.run("tiles", if (w.kind == "route") "route\n${w.geometry}" else "area\n${w.geometry}\t${w.radius}")
            .lines().filter { it.isNotEmpty() }

    /** Minutes between background checks, stretched if the list is large. */
    fun minutes(store: Store): Int {
        val count = store.watches().filter { it.enabled }.flatMap { tiles(it) }.distinct().size
        val window = Math.floorMod(store.toHour - store.fromHour, 24).let { if (it == 0) 24 else it } * 60
        return Core.run("interval", "${store.interval}\t$window\t${maxOf(count, 1)}").toIntOrNull() ?: 30
    }

    fun inWindow(store: Store): Boolean {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val a = store.fromHour
        val b = store.toHour
        return if (a < b) h in a until b else if (a > b) h >= a || h < b else true
    }

    /**
     * Fetches, filters and notifies. Returns a short summary for the chat.
     * Synchronised so the background job and "check now" never overlap.
     */
    @Synchronized
    fun check(context: Context): String {
        val store = Store(context)
        if (store.apiKey.isEmpty()) return finish(store, "Add your TomTom key in Settings first.")
        val watches = store.watches().filter { it.enabled }
        if (watches.isEmpty()) return finish(store, "Nothing to check yet. Tell me a journey or a place.")
        val net = Net(store.apiKey)
        val cache = HashMap<String, List<String>>()
        val old = store.json("seen")
        val seen = HashMap<String, Int>()
        for (i in 0 until old.length()) {
            val o = old.getJSONObject(i)
            seen[o.getString("k")] = o.getInt("m")
        }
        val current = JSONArray()
        val nowSeen = JSONArray()
        val log = store.json("log")
        val fresh = ArrayList<JSONObject>()
        var problem = ""
        for (w in watches) {
            try {
                val rows = ArrayList<String>()
                for (box in tiles(w)) {
                    rows += cache[box] ?: run {
                        if (!store.takeRequest(today(), DAILY_CAP)) {
                            throw IllegalStateException("Today's free checks are used up.")
                        }
                        net.incidents(box).also { cache[box] = it }
                    }
                }
                val head = if (w.kind == "route") "route\t${w.geometry}" else "area\t${w.geometry}\t${w.radius}"
                val out = Core.run("evaluate", (listOf(head) + rows).joinToString("\n"))
                for (line in out.lines().filter { it.isNotEmpty() }) {
                    val f = line.split('\t', limit = 5)
                    val mins = f[1].toInt()
                    val k = "${w.id}:${f[0]}"
                    val item = JSONObject().put("watch", w.title).put("title", f[3]).put("body", f[4])
                        .put("blocked", f[2] == "2").put("at", System.currentTimeMillis()).put("k", k)
                    current.put(item)
                    // Notify once, and again only if the delay grows by 10 minutes.
                    val before = seen[k]
                    if (before == null || mins >= before + 10) {
                        fresh.add(item)
                        nowSeen.put(JSONObject().put("k", k).put("m", mins))
                    } else {
                        nowSeen.put(JSONObject().put("k", k).put("m", before))
                    }
                }
            } catch (e: Exception) {
                problem = e.message ?: "Couldn't reach the traffic service."
                // Keep what we knew, so a failed check doesn't re-notify or blank the screen.
                val prefix = "${w.id}:"
                seen.filterKeys { it.startsWith(prefix) }.forEach { (k, m) ->
                    nowSeen.put(JSONObject().put("k", k).put("m", m))
                }
                val previous = store.json("current")
                for (i in 0 until previous.length()) {
                    val o = previous.getJSONObject(i)
                    if (o.getString("k").startsWith(prefix)) current.put(o)
                }
            }
        }
        // A place may have been deleted or paused while we were fetching.
        synchronized(Store.LOCK) {
            val live = store.watches().filter { it.enabled }.map { "${it.id}:" }
            fun alive(k: String) = live.any { k.startsWith(it) }
            for (i in current.length() - 1 downTo 0) {
                if (!alive(current.getJSONObject(i).getString("k"))) current.remove(i)
            }
            fresh.retainAll { alive(it.getString("k")) }
            store.putJson("current", current)
        }
        val history = JSONArray()
        fresh.forEach { history.put(it) }
        for (i in 0 until log.length()) if (history.length() < 100) history.put(log.get(i))
        store.putJson("seen", nowSeen)
        store.putJson("log", history)
        fresh.forEach { notify(context, it) }

        val found = current.length()
        val summary = when {
            problem.isNotEmpty() -> problem
            found == 0 -> "All clear on everything you're watching."
            found == 1 -> "1 problem found. See Updates."
            else -> "$found problems found. See Updates."
        }
        return finish(store, summary)
    }

    private fun finish(store: Store, text: String): String {
        store.status = "${SimpleDateFormat("EEE HH:mm", Locale.UK).format(Date())}: $text"
        return text
    }

    private fun notify(context: Context, item: JSONObject) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Traffic alerts", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(context, 0,
            Intent(context, MainActivity::class.java).putExtra("tab", "updates")
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val text = "${item.getString("watch")}\n${item.getString("body")}"
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(item.getString("title"))
            .setContentText(item.getString("body"))
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        nm.notify(item.getString("k").hashCode(), n)
    }
}

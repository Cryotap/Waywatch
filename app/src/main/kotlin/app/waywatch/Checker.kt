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
        val watches = store.watches().filter { it.enabled }
        val rules = watches.joinToString("\n") { "${it.id}\t${it.kind}\t${it.value}\t${it.company}" }
        val byId = watches.associateBy { it.id.toString() }
        val old = store.json("seen")
        val seen = (0 until old.length()).map { old.getString(it) }.toCollection(LinkedHashSet())
        val previous = store.json("current")
        val current = JSONArray()
        val fresh = ArrayList<JSONObject>()
        val health = StringBuilder()
        var unread = 0
        for (source in store.sources()) {
            try {
                val out = Core.run("evaluate", "${source.name}\n$rules\n=HTML=\n${Net.page(source.url)}").lines()
                val count = out.first().removePrefix("#").toInt()
                health.append("${source.name}: ")
                    .append(if (count > 0) "read $count bus notices" else "no notices could be read")
                    .append('\n')
                for (line in out.drop(1)) {
                    val f = line.split('\t', limit = 3)
                    val w = byId[f[0]] ?: continue
                    val k = "${w.id}|${source.name}|${f[1]}"
                    val item = JSONObject().put("watch", "${w.title} \u00b7 ${source.name}").put("title", f[1])
                        .put("body", f[2]).put("at", System.currentTimeMillis()).put("k", k)
                        .put("source", source.name)
                    current.put(item)
                    // Notify once per notice.
                    if (seen.add(k)) fresh.add(item)
                }
            } catch (e: Exception) {
                unread++
                health.append("${source.name}: couldn't open the page (${e.message})\n")
                // Keep what we knew from this company.
                for (i in 0 until previous.length()) {
                    val o = previous.getJSONObject(i)
                    if (o.getString("source") == source.name) current.put(o)
                }
            }
        }
        store.health = health.toString().trim()
        // Something may have been deleted or paused while we were fetching.
        synchronized(Store.LOCK) {
            val live = store.watches().filter { it.enabled }.map { "${it.id}|" }
            fun alive(k: String) = live.any { k.startsWith(it) }
            for (i in current.length() - 1 downTo 0) {
                if (!alive(current.getJSONObject(i).getString("k"))) current.remove(i)
            }
            fresh.retainAll { alive(it.getString("k")) }
            store.putJson("current", current)
        }
        val keep = JSONArray()
        seen.toList().takeLast(1000).forEach { keep.put(it) }
        store.putJson("seen", keep)
        val log = store.json("log")
        val history = JSONArray()
        fresh.forEach { history.put(it) }
        for (i in 0 until log.length()) if (history.length() < 100) history.put(log.get(i))
        store.putJson("log", history)
        fresh.forEach { notify(context, it) }

        val found = current.length()
        val summary = when {
            watches.isEmpty() -> "Nothing to check yet. Tell me your bus numbers."
            found == 1 -> "1 notice found. See Updates."
            found > 1 -> "$found notices found. See Updates."
            unread > 0 -> "No notices found, but some pages couldn't be opened. See Updates."
            else -> "No notices found for your buses or streets."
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

package app.waywatch

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

private val BG = Color.parseColor("#0F1720")
private val CARD = Color.parseColor("#1B2733")
private val ACCENT = Color.parseColor("#FFB020")
private val TEXT = Color.parseColor("#F2F5F8")
private val MUTED = Color.parseColor("#93A4B5")
private val ALERT = Color.parseColor("#FF6B5E")

class MainActivity : Activity() {
    private lateinit var store: Store
    private lateinit var content: FrameLayout
    private lateinit var heading: TextView
    private lateinit var scrim: View
    private lateinit var drawer: LinearLayout
    private val worker = Executors.newSingleThreadExecutor()
    private var tab = "chat"
    private var draft = ""

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        val root = FrameLayout(this)
        root.setBackgroundColor(BG)
        // Keep clear of the status bar, navigation bar and keyboard.
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                v.setPadding(i.left, i.top, i.right, i.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }

        val page = column()
        val bar = LinearLayout(this)
        bar.gravity = Gravity.CENTER_VERTICAL
        val burger = text("☰", 26f, TEXT)
        burger.contentDescription = "Menu"
        burger.setPadding(dp(16), dp(10), dp(16), dp(10))
        burger.setOnClickListener { menu(true) }
        heading = text("", 20f, TEXT)
        bar.addView(burger)
        bar.addView(heading)
        page.addView(bar)
        content = FrameLayout(this)
        page.addView(content, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        root.addView(page)

        scrim = View(this)
        scrim.setBackgroundColor(Color.parseColor("#99000000"))
        scrim.setOnClickListener { menu(false) }
        root.addView(scrim, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        drawer = column()
        drawer.setBackgroundColor(CARD)
        drawer.isClickable = true
        drawer.setPadding(dp(8), dp(24), dp(8), dp(8))
        val brand = text("Waywatch", 24f, ACCENT)
        brand.setPadding(dp(16), 0, 0, dp(16))
        drawer.addView(brand)
        listOf("chat" to "Home", "saved" to "My places", "updates" to "Updates", "settings" to "Settings")
            .forEach { (id, label) ->
                val item = text(label, 18f, TEXT)
                item.setPadding(dp(16), dp(14), dp(16), dp(14))
                item.setOnClickListener { show(id) }
                drawer.addView(item)
            }
        root.addView(drawer, FrameLayout.LayoutParams(dp(260), MATCH_PARENT, Gravity.START))

        setContentView(root)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        CheckJob.schedule(this)
        show(intent.getStringExtra("tab") ?: savedInstanceState?.getString("tab") ?: "chat")
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra("tab")?.let { show(it) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("tab", tab)
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            drawer.visibility == View.VISIBLE -> menu(false)
            tab != "chat" -> show("chat")
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    private fun menu(open: Boolean) {
        val v = if (open) View.VISIBLE else View.GONE
        scrim.visibility = v
        drawer.visibility = v
    }

    private fun show(name: String) {
        tab = name
        menu(false)
        content.removeAllViews()
        heading.text = when (name) {
            "saved" -> "My places"
            "updates" -> "Updates"
            "settings" -> "Settings"
            else -> "Waywatch"
        }
        content.addView(when (name) {
            "saved" -> savedPage()
            "updates" -> updatesPage()
            "settings" -> settingsPage()
            else -> chatPage()
        })
    }

    // ---- chat ----

    private fun chatPage(): View {
        val page = column()
        val messages = column()
        messages.setPadding(dp(12), dp(8), dp(12), dp(8))
        val scroll = ScrollView(this)
        scroll.addView(messages)
        page.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        val history = store.json("chat")
        if (history.length() == 0) {
            bubble(messages, "Hi, I watch your roads. Try \"from NE1 7RU to Hexham\" or \"watch Gateshead\"." +
                if (store.apiKey.isEmpty()) " First, add your free TomTom key in Settings (☰)." else "", false)
        }
        for (i in 0 until history.length()) {
            val m = history.getJSONObject(i)
            bubble(messages, m.getString("t"), m.getBoolean("me"))
        }

        val row = LinearLayout(this)
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(12), dp(4), dp(12), dp(8))
        val box = field("Journey, place or question", draft)
        box.imeOptions = EditorInfo.IME_ACTION_SEND
        val send = button("Send")
        val submit = {
            val message = box.text.toString().trim()
            if (message.isNotEmpty()) {
                box.setText("")
                draft = ""
                remember(message, true)
                ask(message)
                show("chat")
            }
        }
        send.setOnClickListener { submit() }
        box.setOnEditorActionListener { _, _, _ -> submit(); true }
        box.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { draft = s?.toString() ?: "" }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        row.addView(box, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        row.addView(send)
        page.addView(row)
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        return page
    }

    private fun bubble(parent: LinearLayout, message: String, mine: Boolean) {
        val t = text(message, 16f, if (mine) BG else TEXT)
        t.background = round(if (mine) ACCENT else CARD)
        t.setPadding(dp(14), dp(10), dp(14), dp(10))
        t.maxWidth = dp(300)
        val lp = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
        lp.gravity = if (mine) Gravity.END else Gravity.START
        lp.topMargin = dp(8)
        parent.addView(t, lp)
    }

    private fun remember(message: String, mine: Boolean) {
        val a = store.json("chat")
        a.put(JSONObject().put("t", message).put("me", mine))
        while (a.length() > 60) a.remove(0)
        store.putJson("chat", a)
    }

    private fun reply(message: String) {
        remember(message, false)
        runOnUiThread { if (!isDestroyed && tab == "chat") show("chat") }
    }

    /** The core decides what was meant; this carries it out off the UI thread. */
    private fun ask(message: String) {
        worker.execute {
            try {
                val pending = store.json("pending")
                val out = Core.run("chat", "${pending.optString(0)}\t${pending.optString(1)}\t$message")
                    .split('\t', limit = 6)
                val (action, a, b) = out
                store.putJson("pending", org.json.JSONArray().put(out[3]).put(out[4]))
                when (action) {
                    "route", "area" -> add(action, a, b)
                    "list" -> reply(listText())
                    "remove" -> reply(remove(a))
                    "check" -> reply(Checker.check(applicationContext))
                    else -> reply(out[5])
                }
            } catch (e: Exception) {
                reply(e.message ?: "Something went wrong. Try again.")
            }
        }
    }

    private fun add(kind: String, a: String, b: String) {
        if (store.apiKey.isEmpty()) {
            reply("I need your free TomTom key first. Open ☰ > Settings, paste it in, then send that again.")
            return
        }
        val net = Net(store.apiKey)
        val start = net.find(a)
        val watch = if (kind == "route") {
            val end = net.find(b)
            Watch(System.currentTimeMillis(), kind, "${start.name} → ${end.name}", net.route(start, end), 0, true)
        } else {
            Watch(System.currentTimeMillis(), kind, start.name, "${start.lat},${start.lon}", b.toInt().coerceIn(1609, 24 * 1609), true)
        }
        synchronized(Store.LOCK) { store.save(store.watches() + watch) }
        CheckJob.schedule(applicationContext)
        val miles = if (kind == "area") " (${Math.round(watch.radius / 1609.0)} miles around)" else ""
        val every = Checker.minutes(store)
        reply("Added: ${watch.title}$miles. I'll check every $every minutes. Wrong place? Say \"remove " +
            "${store.watches().size}\" and try a postcode.")
        reply(Checker.check(applicationContext))
    }

    private fun listText(): String {
        val list = store.watches()
        if (list.isEmpty()) return "Your list is empty."
        return list.mapIndexed { i, w -> "${i + 1}. ${w.title}${if (w.enabled) "" else " (paused)"}" }
            .joinToString("\n")
    }

    private fun remove(what: String): String {
        val list = store.watches()
        val n = what.toIntOrNull()
        val matches = if (n != null) listOfNotNull(list.getOrNull(n - 1))
        else list.filter { it.title.contains(what, ignoreCase = true) }
        return when {
            matches.isEmpty() -> "I couldn't find that. Say \"list\" to see the numbers."
            matches.size > 1 -> "More than one matches. Use a number:\n${listText()}"
            else -> {
                delete(matches[0])
                "Removed: ${matches[0].title}"
            }
        }
    }

    private fun delete(w: Watch) {
        synchronized(Store.LOCK) {
            store.save(store.watches().filter { it.id != w.id })
            val current = store.json("current")
            for (i in current.length() - 1 downTo 0) {
                if (current.getJSONObject(i).getString("k").startsWith("${w.id}:")) current.remove(i)
            }
            store.putJson("current", current)
        }
        CheckJob.schedule(applicationContext)
    }

    // ---- saved places ----

    private fun savedPage(): View = scrolling { page ->
        val list = store.watches()
        if (list.isEmpty()) page.addView(text("Nothing saved yet. Add a journey or place on Home.", 16f, MUTED))
        list.forEach { w ->
            val card = card()
            card.addView(text(w.title, 17f, TEXT))
            card.addView(text(if (w.kind == "route") "Journey" else "Area, ${Math.round(w.radius / 1609.0)} miles",
                14f, MUTED))
            @Suppress("UseSwitchCompatOrMaterialCode")
            val on = Switch(this)
            on.text = "Alerts"
            on.setTextColor(TEXT)
            on.isChecked = w.enabled
            on.setOnCheckedChangeListener { _, checked ->
                change(w.copy(enabled = checked))
            }
            card.addView(on)
            val row = LinearLayout(this)
            val edit = button("Edit")
            edit.setOnClickListener { edit(w) }
            val remove = button("Delete")
            remove.setOnClickListener {
                AlertDialog.Builder(this).setMessage("Delete ${w.title}?")
                    .setPositiveButton("Delete") { _, _ -> delete(w); show("saved") }
                    .setNegativeButton("Cancel", null).show()
            }
            row.addView(edit)
            row.addView(remove)
            card.addView(row)
            page.addView(card, spaced())
        }
    }

    private fun change(w: Watch) {
        synchronized(Store.LOCK) { store.save(store.watches().map { if (it.id == w.id) w else it }) }
        CheckJob.schedule(applicationContext)
    }

    private fun edit(w: Watch) {
        val form = column()
        form.setPadding(dp(20), dp(8), dp(20), 0)
        val name = field("Name", w.title)
        form.addView(name)
        val miles = field("Radius in miles", Math.round(w.radius / 1609.0).toString())
        miles.inputType = InputType.TYPE_CLASS_NUMBER
        name.setTextColor(Color.BLACK)
        miles.setTextColor(Color.BLACK)
        if (w.kind == "area") form.addView(miles)
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
            .setTitle("Edit")
            .setView(form)
            .setPositiveButton("Save") { _, _ ->
                val title = name.text.toString().trim().ifEmpty { w.title }
                val radius = if (w.kind == "area") {
                    ((miles.text.toString().toIntOrNull() ?: 5).coerceIn(1, 24)) * 1609
                } else 0
                change(w.copy(title = title, radius = radius))
                show("saved")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---- updates ----

    private fun updatesPage(): View = scrolling { page ->
        val now = button("Check now")
        now.setOnClickListener {
            now.isEnabled = false
            now.text = "Checking…"
            worker.execute {
                try {
                    Checker.check(applicationContext)
                } catch (e: Exception) {
                    store.status = e.message ?: "Check failed"
                }
                runOnUiThread { if (!isDestroyed && tab == "updates") show("updates") }
            }
        }
        page.addView(now)
        page.addView(text(store.status, 14f, MUTED))
        page.addView(text("${store.used(Checker.today())} of 75 free checks used today", 14f, MUTED))

        fun section(title: String, name: String, empty: String) {
            val h = text(title, 18f, ACCENT)
            h.setPadding(0, dp(16), 0, 0)
            page.addView(h)
            val items = store.json(name)
            if (items.length() == 0) page.addView(text(empty, 15f, MUTED))
            val time = SimpleDateFormat("EEE d MMM, HH:mm", Locale.UK)
            for (i in 0 until items.length()) {
                val o = items.getJSONObject(i)
                val card = card()
                card.addView(text(o.getString("title"), 17f, if (o.getBoolean("blocked")) ALERT else TEXT))
                card.addView(text(o.getString("body"), 15f, TEXT))
                card.addView(text("${o.getString("watch")}\n${time.format(Date(o.getLong("at")))}", 13f, MUTED))
                page.addView(card, spaced())
            }
        }
        section("Right now", "current", "No problems known.")
        section("Alert history", "log", "No alerts yet.")
    }

    // ---- settings ----

    private fun settingsPage(): View = scrolling { page ->
        page.addView(text("TomTom API key (free, from developer.tomtom.com)", 14f, MUTED))
        val key = field("Paste key", store.apiKey)
        key.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        page.addView(key)
        fun number(label: String, value: Int): EditText {
            page.addView(text(label, 14f, MUTED))
            val f = field(label, value.toString())
            f.inputType = InputType.TYPE_CLASS_NUMBER
            page.addView(f)
            return f
        }
        val every = number("Check every (minutes, at least 15)", store.interval)
        val from = number("Start checking at (hour, 0-23)", store.fromHour)
        val to = number("Stop checking at (hour, 0-23)", store.toHour)
        val save = button("Save")
        save.setOnClickListener {
            store.apiKey = key.text.toString()
            store.interval = (every.text.toString().toIntOrNull() ?: 30).coerceIn(15, 720)
            store.fromHour = (from.text.toString().toIntOrNull() ?: 6).coerceIn(0, 23)
            store.toHour = (to.text.toString().toIntOrNull() ?: 20).coerceIn(0, 23)
            CheckJob.schedule(applicationContext)
            show("chat")
        }
        page.addView(save)
        page.addView(text("Android may delay background checks to save battery. For the most reliable alerts, " +
            "set Waywatch's battery use to Unrestricted in your phone's app settings.", 14f, MUTED))
    }

    // ---- small view helpers ----

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun scrolling(fill: (LinearLayout) -> Unit): View {
        val page = column()
        page.setPadding(dp(16), dp(8), dp(16), dp(24))
        fill(page)
        return ScrollView(this).apply { addView(page) }
    }

    private fun text(value: String, size: Float, color: Int) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
    }

    private fun field(hintText: String, value: String) = EditText(this).apply {
        hint = hintText
        setText(value)
        setSingleLine(true)
        setTextColor(TEXT)
        setHintTextColor(MUTED)
    }

    private fun button(label: String) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(BG)
        background = round(ACCENT)
        setPadding(dp(18), 0, dp(18), 0)
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, dp(44)).apply {
            topMargin = dp(8)
            marginEnd = dp(8)
        }
    }

    private fun round(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(14).toFloat()
    }

    private fun card() = column().apply {
        background = round(CARD)
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }

    private fun spaced() = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) }
}

package com.matrix.launcher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private data class AppEntry(val label: String, val pkg: String)

    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var rain: MatrixRainView
    private lateinit var statusBar: TextView
    private lateinit var appList: LinearLayout
    private lateinit var appScroll: ScrollView
    private lateinit var terminal: TextView
    private lateinit var terminalScroll: ScrollView
    private lateinit var input: EditText

    private val ui = Handler(Looper.getMainLooper())
    private var apps: List<AppEntry> = emptyList()
    private val history = mutableListOf<String>()
    private var historyPos = -1

    private val themes = linkedMapOf(
        "green" to "#00FF41",
        "amber" to "#FFB000",
        "cyan" to "#00E5FF",
        "red" to "#FF3B3B",
        "white" to "#E6FFE6"
    )

    private val statusTicker = object : Runnable {
        override fun run() {
            statusBar.text = buildStatus()
            ui.postDelayed(this, 1000)
        }
    }

    // ---------- lifecycle ----------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("matrix", Context.MODE_PRIVATE)

        val accent = accent()

        rain = MatrixRainView(this).apply {
            tint = accent
            rainEnabled = prefs.getBoolean("rain", true)
        }

        statusBar = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setTextColor(accent)
            setPadding(0, 0, 0, 12)
        }

        appList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        appScroll = ScrollView(this).apply { addView(appList) }

        terminal = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 13f
            setTextColor(accent)
            setLineSpacing(0f, 1.15f)
        }
        terminalScroll = ScrollView(this).apply { addView(terminal) }

        val promptLabel = TextView(this).apply {
            text = "root@matrix:~$ "
            typeface = Typeface.MONOSPACE
            textSize = 13f
            setTextColor(accent)
        }

        input = EditText(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 13f
            setTextColor(accent)
            setHintTextColor(Color.argb(120, Color.red(accent), Color.green(accent), Color.blue(accent)))
            hint = "type 'help' or an app name"
            background = null
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_DONE
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    runCommand(text.toString())
                    setText("")
                    true
                } else false
            }
            setOnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN) when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP -> { recallHistory(-1); return@setOnKeyListener true }
                    KeyEvent.KEYCODE_DPAD_DOWN -> { recallHistory(+1); return@setOnKeyListener true }
                }
                false
            }
        }

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(promptLabel)
            addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 110, 40, 40)
            addView(statusBar)
            addView(appScroll, LinearLayout.LayoutParams(-1, 0, 1.2f))
            addView(terminalScroll, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(inputRow)
        }

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(rain, FrameLayout.LayoutParams(-1, -1))
            addView(column, FrameLayout.LayoutParams(-1, -1))
        }
        setContentView(root)

        loadApps()
        renderApps()
        print(bootBanner())
    }

    override fun onResume() {
        super.onResume()
        ui.post(statusTicker)
        loadApps()
        renderApps()
    }

    override fun onPause() {
        super.onPause()
        ui.removeCallbacks(statusTicker)
    }

    // Home launcher: the back button does nothing here, as on a stock launcher.
    @Deprecated("Launcher home screen")
    override fun onBackPressed() {}

    // ---------- apps ----------

    private fun loadApps() {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        apps = packageManager.queryIntentActivities(intent, 0)
            .map { AppEntry(it.loadLabel(packageManager).toString(), it.activityInfo.packageName) }
            .filter { it.pkg != packageName }
            .distinctBy { it.pkg }
            .sortedBy { it.label.lowercase(Locale.ROOT) }
    }

    private fun renderApps() {
        appList.removeAllViews()
        val accent = accent()
        apps.forEachIndexed { index, app ->
            appList.addView(TextView(this).apply {
                text = String.format(Locale.ROOT, "[%03d] %s", index, app.label.uppercase(Locale.ROOT))
                typeface = Typeface.MONOSPACE
                textSize = 14f
                setTextColor(accent)
                setPadding(0, 10, 0, 10)
                setOnClickListener { launch(app) }
                setOnLongClickListener {
                    val info = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                        .setData(android.net.Uri.parse("package:${app.pkg}"))
                    startActivity(info)
                    true
                }
            })
        }
        if (apps.isEmpty()) {
            appList.addView(TextView(this).apply {
                text = "no applications found"
                typeface = Typeface.MONOSPACE
                setTextColor(accent)
            })
        }
    }

    private fun launch(app: AppEntry) {
        val intent = packageManager.getLaunchIntentForPackage(app.pkg)
        if (intent != null) {
            print("> launching ${app.label}")
            startActivity(intent)
        } else {
            print("! cannot launch ${app.label}")
        }
    }

    private fun findApp(query: String): AppEntry? {
        val q = query.trim().lowercase(Locale.ROOT)
        return apps.firstOrNull { it.label.lowercase(Locale.ROOT) == q }
            ?: apps.firstOrNull { it.label.lowercase(Locale.ROOT).contains(q) }
    }

    // ---------- terminal ----------

    private fun print(text: String) {
        terminal.append(text + "\n")
        terminalScroll.post { terminalScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun runCommand(raw: String) {
        val line = raw.trim()
        if (line.isEmpty()) return
        history.add(line)
        historyPos = history.size
        print("root@matrix:~$ $line")

        val parts = line.split(" ", limit = 2)
        val cmd = parts[0].lowercase(Locale.ROOT)
        val arg = parts.getOrElse(1) { "" }.trim()

        when (cmd) {
            "help" -> print(HELP)
            "ls", "apps" -> apps.forEachIndexed { i, a -> print(String.format(Locale.ROOT, "[%03d] %s", i, a.label)) }
            "run", "open" -> findApp(arg)?.let { launch(it) } ?: print("! no app matching '$arg'")
            "clock", "date" -> print(SimpleDateFormat("EEE dd MMM yyyy  HH:mm:ss", Locale.ROOT).format(Date()))
            "bat", "battery" -> print(batteryInfo())
            "uptime" -> print("uptime: ${formatDuration(SystemClock.elapsedRealtime())}")
            "mem" -> print(memInfo())
            "sys" -> print(sysInfo())
            "theme" -> setTheme(arg)
            "rain" -> setRain(arg)
            "whoami" -> print("neo")
            "sudo" -> print("nice try. permission denied: you are not the one.")
            "hack" -> hackSequence()
            "settings" -> startActivity(Intent(Settings.ACTION_SETTINGS))
            "clear", "cls" -> terminal.text = ""
            else -> {
                val app = findApp(line)
                if (app != null) launch(app) else print("command not found: $cmd")
            }
        }
    }

    private fun recallHistory(delta: Int) {
        if (history.isEmpty()) return
        historyPos = (historyPos + delta).coerceIn(0, history.size)
        input.setText(history.getOrNull(historyPos) ?: "")
        input.setSelection(input.text.length)
    }

    private fun hackSequence() {
        val lines = listOf(
            "[+] bypassing launcher firewall...",
            "[+] scanning 0x7FF... 0x9A2...",
            "[+] injecting neon overlay",
            "[+] decrypting wallpaper... ok",
            "[+] access granted. welcome back, neo."
        )
        lines.forEachIndexed { i, s -> ui.postDelayed({ print(s) }, (i + 1) * 300L) }
    }

    private fun setTheme(name: String) {
        val hex = themes[name.lowercase(Locale.ROOT)]
        if (hex == null) {
            print("themes: ${themes.keys.joinToString(", ")}")
            return
        }
        prefs.edit().putString("theme", name.lowercase(Locale.ROOT)).apply()
        applyAccent(Color.parseColor(hex))
        print("theme set: $name")
    }

    private fun setRain(arg: String) {
        val on = when (arg.lowercase(Locale.ROOT)) {
            "on" -> true
            "off" -> false
            else -> { print("usage: rain on|off"); return }
        }
        prefs.edit().putBoolean("rain", on).apply()
        rain.rainEnabled = on
        print("digital rain: ${if (on) "on" else "off"}")
    }

    private fun applyAccent(color: Int) {
        rain.tint = color
        statusBar.setTextColor(color)
        terminal.setTextColor(color)
        input.setTextColor(color)
        renderApps()
    }

    private fun accent(): Int {
        val name = prefs.getString("theme", "green") ?: "green"
        return Color.parseColor(themes[name] ?: "#00FF41")
    }

    // ---------- status & info ----------

    private fun buildStatus(): String {
        val time = SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(Date())
        val bat = batteryLevel()
        val up = formatDuration(SystemClock.elapsedRealtime())
        return "[$time]  BAT $bat%  UP $up  APPS ${apps.size}"
    }

    private fun batteryLevel(): Int {
        val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        return bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    }

    private fun batteryInfo(): String {
        val status = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val charging = status?.let {
            val s = it.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            s == BatteryManager.BATTERY_STATUS_CHARGING || s == BatteryManager.BATTERY_STATUS_FULL
        } ?: false
        val temp = (status?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
        return "battery: ${batteryLevel()}%  ${if (charging) "charging" else "discharging"}  temp ${temp}°C"
    }

    private fun memInfo(): String {
        val rt = Runtime.getRuntime()
        val usedMb = (rt.totalMemory() - rt.freeMemory()) / 1_048_576
        val maxMb = rt.maxMemory() / 1_048_576
        return "heap: ${usedMb}MB / ${maxMb}MB"
    }

    private fun sysInfo(): String =
        "device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}\n" +
            "android: ${android.os.Build.VERSION.RELEASE} (sdk ${android.os.Build.VERSION.SDK_INT})\n" +
            "cores: ${Runtime.getRuntime().availableProcessors()}\n" +
            "apps: ${apps.size}"

    private fun formatDuration(ms: Long): String {
        val s = ms / 1000
        return String.format(Locale.ROOT, "%02dh %02dm %02ds", s / 3600, (s % 3600) / 60, s % 60)
    }

    private fun bootBanner(): String = """
        MATRIX OS v1.0  //  type 'help' to begin
        Wake up, Neo...
    """.trimIndent()

    companion object {
        private const val HELP = """commands:
  help            this list
  apps | ls       list installed apps
  run <name>      launch an app (or just type its name)
  clock           date and time
  bat             battery details
  uptime          time since boot
  mem             launcher memory
  sys             device info
  theme <name>    green | amber | cyan | red | white
  rain on|off     toggle digital rain
  hack            run the fake intrusion sequence
  settings        open system settings
  clear           clear terminal
  tip: long-press an app to open its info page"""
    }
}

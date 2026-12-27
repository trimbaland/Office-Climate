package com.officeclimate

import android.os.Bundle
import android.widget.*
import androidx.activity.ComponentActivity
import com.google.home.*
import com.google.home.matter.standard.*
import com.google.home.google.Time
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.util.Locale

// Read-only diagnostic. No automation creation, commands, credentials or household logging.
internal object OfficeHomeClient {
    private var instance: HomeClient? = null
    @Synchronized fun get(context: android.content.Context): HomeClient {
        return instance ?: Home.getClient(context.applicationContext, HomeConfig(
            coroutineContext = Dispatchers.IO,
            factoryRegistry = FactoryRegistry(
                traits = listOf(TemperatureMeasurement, RelativeHumidityMeasurement, OnOff, Time),
                types = listOf(TemperatureSensorDevice, HumiditySensorDevice, OnOffPluginUnitDevice)
            )
        )).also { instance = it }
    }
}

class HomeConnectionActivity : ComponentActivity() {
    private var scope: CoroutineScope? = null
    private var phase = "Native activity setup"
    private lateinit var homeClient: HomeClient
    private lateinit var status: TextView
    private lateinit var results: LinearLayout
    private lateinit var connect: Button
    private lateinit var refresh: Button
    private var work: Job? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        HomeDiagnostics.stage(phase)
        super.onCreate(savedInstanceState)
        val ink = 0xfff2f5fa.toInt(); val muted = 0xffa9b5c7.toInt()
        fun dp(n: Int) = (n*resources.displayMetrics.density+.5f).toInt()
        fun style(b: Button, primary: Boolean) = b.apply {
            isAllCaps = false; textSize = 16f; setTextColor(if (primary) 0xff121722.toInt() else ink)
            background = android.graphics.drawable.GradientDrawable().apply { setColor(if (primary) 0xffa7dce8.toInt() else 0xff2c384c.toInt()); cornerRadius = dp(14).toFloat() }
            layoutParams = LinearLayout.LayoutParams(-1,dp(52)).apply { topMargin = dp(10) }
        }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20),dp(20),dp(20),dp(28)) }
        val scroller = ScrollView(this).apply { setBackgroundColor(0xff121722.toInt()) }; scroller.addView(root); setContentView(scroller)
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            scroller.setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                android.view.WindowInsets.CONSUMED
            }
            scroller.requestApplyInsets()
        }
        root.addView(TextView(this).apply { text = "Google Home connection"; textSize = 26f; setTextColor(ink) })
        root.addView(TextView(this).apply { text = "Connect once so the app can read your sensor and plug. This screen only reads; it changes nothing in your home."; textSize = 15f; setTextColor(muted); setPadding(0,dp(8),0,0) })
        root.addView(TextView(this).apply {
            text = "Build " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ") · " + BuildConfig.GIT_SHA.take(7) +
                " · coroutine ABI " + (if (SdkRuntimeProbe.missing() == null) "OK" else "MISSING")
            textSize = 12f; setTextColor(muted); setPadding(0,dp(8),0,0)
        })
        status = TextView(this).apply { text = "Starting SDK…"; textSize = 16f; setTextColor(ink); setPadding(0,dp(18),0,dp(8)) }; root.addView(status)
        connect = Button(this).apply { text = "Connect Google Home"; isEnabled = false }; style(connect,true); root.addView(connect)
        refresh = Button(this).apply { text = "Find my devices"; isEnabled = false }; style(refresh,false); root.addView(refresh)
        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; root.addView(results)
        val back = Button(this).apply { text = "Back to dashboard"; setOnClickListener { finish() } }; style(back,false); root.addView(back)
        val diagnostic = Button(this).apply { text = "Copy diagnostic"; visibility = android.view.View.GONE }; style(diagnostic,false); root.addView(diagnostic)
        fun fail(where: String, e: Throwable) {
            val report = HomeDiagnostics.record(this, where, e)
            status.text = "Google Home initialization failed at: " + where + "\n" + e.javaClass.simpleName + ": " + (HomeDiagnostics.sanitise(e.message) ?: "") + "\nTap Copy diagnostic to share the technical report."
            diagnostic.visibility = android.view.View.VISIBLE
            diagnostic.setOnClickListener {
                val cb = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cb.setPrimaryClip(android.content.ClipData.newPlainText("Office Climate diagnostic", report))
                Toast.makeText(this, "Diagnostic copied", Toast.LENGTH_SHORT).show()
            }
        }
        try {
            phase = "Check Google Play services"; HomeDiagnostics.stage(phase)
            val gms = packageManager.getPackageInfo("com.google.android.gms", 0).versionName ?: "unknown"
            val version = gms.substringBefore(" ").split(".").mapNotNull { it.toIntOrNull() }
            if (version.size >= 3 && (version[0]*10000 + version[1]*100 + version[2]) < 264332) {
                status.text = "Google Play services " + gms + " is older than required 26.43.32. Update it and reopen this screen."
                root.addView(Button(this).apply { text = "Update Google Play services"; setOnClickListener {
                    try { startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://play.google.com/store/apps/details?id=com.google.android.gms"))) }
                    catch (_: Exception) { Toast.makeText(this@HomeConnectionActivity,"Open Google Play Store manually",Toast.LENGTH_LONG).show() }
                } })
                return
            }
            phase = "Check SDK coroutine ABI"; HomeDiagnostics.stage(phase)
            SdkRuntimeProbe.missing()?.let { missing ->
                // Refuse to start the SDK rather than let its background coroutine crash the process.
                fail(phase, IllegalStateException("Packaged kotlinx-coroutines is incompatible with Google Home SDK 17.12.0: $missing"))
                return
            }
            phase = "Create coroutine scope"; HomeDiagnostics.stage(phase)
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, error -> runOnUiThread { if (!isDestroyed) fail(phase,error) } })
            phase = "Create Google Home client"; HomeDiagnostics.stage(phase)
            homeClient = OfficeHomeClient.get(this)
            phase = "Register permission activity"; HomeDiagnostics.stage(phase)
            homeClient.registerActivityResultCallerForPermissions(this)
            phase = "Connection screen ready"; HomeDiagnostics.stage(phase)
            status.text = "Authorize using the Google account you added as a test user."
            connect.isEnabled = true; refresh.isEnabled = true
            connect.setOnClickListener { runOperation(true) }
            refresh.setOnClickListener { runOperation(false) }
        } catch (e: Exception) { fail(phase,e) }
          catch (e: LinkageError) { fail(phase,e) }
    }
    private fun runOperation(authorize: Boolean) {
        if (work?.isActive == true) return
        results.removeAllViews()
        connect.isEnabled = false; refresh.isEnabled = false
        work = scope?.launch {
            try {
                if (authorize) {
                    phase = "Request permissions"; HomeDiagnostics.stage(phase)
                    status.text = "Waiting for Google authorization…"
                    val permission = homeClient.requestPermissions()
                    if (permission.status != PermissionsResultStatus.SUCCESS) {
                        status.text = "Authorization not granted: " + permission.status
                        return@launch
                    }
                }
                phase = "Check permissions"; HomeDiagnostics.stage(phase)
                status.text = "Checking granted access…"
                val permission = withTimeout(15000) {
                    homeClient.hasPermissions().first { it != PermissionsState.PERMISSIONS_STATE_UNINITIALIZED }
                }
                if (permission != PermissionsState.GRANTED) {
                    status.text = "No granted access. Press Connect Google Home first."
                    return@launch
                }
                HomeDashboardStore.enable(this@HomeConnectionActivity)
                phase = "Discover devices"; HomeDiagnostics.stage(phase)
                status.text = "Discovering devices…"
                val devices = withTimeout(20000) { homeClient.devices().list() }
                var relevant = 0
                for (device in devices.sortedBy { it.name }) {
                    val values = mutableListOf<String>()
                    if (device.has(TemperatureSensorDevice)) {
                        val measurement = read { device.type(TemperatureSensorDevice).first().standardTraits.temperatureMeasurement?.measuredValue?.toDouble()?.div(100.0) }
                        values.add("Temperature: " + (measurement?.takeIf { it in -40.0..85.0 }?.let { String.format(Locale.UK, "%.1f °C", it) } ?: "unavailable"))
                    }
                    if (device.has(HumiditySensorDevice)) {
                        val measurement = read { device.type(HumiditySensorDevice).first().standardTraits.relativeHumidityMeasurement?.measuredValue?.toDouble()?.div(100.0) }
                        values.add("Humidity: " + (measurement?.takeIf { it in 0.0..100.0 }?.let { String.format(Locale.UK, "%.0f%%", it) } ?: "unavailable"))
                    }
                    if (device.has(OnOffPluginUnitDevice)) {
                        val on = read { device.type(OnOffPluginUnitDevice).first().standardTraits.onOff?.onOff }
                        values.add("Plug state: " + when (on) { true -> "On"; false -> "Off"; null -> "unavailable" })
                    }
                    if (values.isNotEmpty()) {
                        relevant++
                        results.addView(TextView(this@HomeConnectionActivity).apply {
                            text = device.name + "\n" + values.joinToString("\n")
                            textSize = 17f; setTextColor(0xfff2f5fa.toInt()); setPadding(0,24,0,24)
                        })
                    }
                }
                OfficeReadOnly.refresh(this@HomeConnectionActivity,homeClient)
                val now = java.text.DateFormat.getDateTimeInstance().format(java.util.Date())
                status.text = if (relevant == 0) "No supported sensor/plug types exposed by the SDK. Check access and device compatibility."
                    else "$relevant supported devices · checked $now (SDK snapshot, not a sensor reporting timestamp)"
            } catch (e: TimeoutCancellationException) {
                status.text = "Google Home timed out. Check connectivity and try again."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                HomeDiagnostics.record(this@HomeConnectionActivity,phase,e)
                status.text = "Google Home error: " + e.javaClass.simpleName + ". Return to the dashboard and reopen for the diagnostic."
            } catch (e: LinkageError) {
                HomeDiagnostics.record(this@HomeConnectionActivity,phase,e)
                status.text = "SDK runtime error: " + e.javaClass.simpleName + ". Return to the dashboard and reopen for the diagnostic."
            } finally {
                connect.isEnabled = true; refresh.isEnabled = true
            }
        }
    }
    private suspend fun <T> read(block: suspend () -> T): T? = try {
        withTimeout(7000) { block() }
    } catch (_: TimeoutCancellationException) { null }
      catch (e: CancellationException) { throw e }
      catch (_: Exception) { null }
    override fun onDestroy() { scope?.cancel(); HomeDiagnostics.clearStage(); super.onDestroy() }
}

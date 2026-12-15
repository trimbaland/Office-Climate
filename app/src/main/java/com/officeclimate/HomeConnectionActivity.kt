package com.officeclimate

import android.os.Bundle
import android.widget.*
import androidx.activity.ComponentActivity
import com.google.home.*
import com.google.home.matter.standard.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.util.Locale

// Read-only diagnostic. No automation creation, commands, credentials or household logging.
private object OfficeHomeClient {
    private var instance: HomeClient? = null
    @Synchronized fun get(context: android.content.Context): HomeClient {
        return instance ?: Home.getClient(context.applicationContext, HomeConfig(
            coroutineContext = Dispatchers.IO,
            factoryRegistry = FactoryRegistry(
                traits = listOf(TemperatureMeasurement, RelativeHumidityMeasurement, OnOff),
                types = listOf(TemperatureSensorDevice, HumiditySensorDevice, OnOffPluginUnitDevice)
            )
        )).also { instance = it }
    }
}

class HomeConnectionActivity : ComponentActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var homeClient: HomeClient
    private lateinit var status: TextView
    private lateinit var results: LinearLayout
    private lateinit var connect: Button
    private lateinit var refresh: Button
    private var work: Job? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(28,28,28,28) }
        val scroller = ScrollView(this); scroller.addView(root); setContentView(scroller)
        root.addView(TextView(this).apply { text = "Google Home connection"; textSize = 24f })
        root.addView(TextView(this).apply { text = "Read-only device discovery. Your existing routines remain unchanged. Values are SDK snapshots and may be delayed." })
        status = TextView(this).apply { text = "Starting SDK…"; textSize = 16f; setPadding(0,20,0,12) }; root.addView(status)
        connect = Button(this).apply { text = "Authorize Google Home"; isEnabled = false }; root.addView(connect)
        refresh = Button(this).apply { text = "Find devices / refresh snapshot"; isEnabled = false }; root.addView(refresh)
        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; root.addView(results)
        try {
            homeClient = OfficeHomeClient.get(this)
            homeClient.registerActivityResultCallerForPermissions(this)
            status.text = "Authorize using the Google account you added as a test user."
            connect.isEnabled = true; refresh.isEnabled = true
            connect.setOnClickListener { runOperation(true) }
            refresh.setOnClickListener { runOperation(false) }
        } catch (e: Exception) {
            status.text = "SDK initialization failed: " + (e.message ?: e.javaClass.simpleName)
        }
    }
    private fun runOperation(authorize: Boolean) {
        if (work?.isActive == true) return
        results.removeAllViews()
        connect.isEnabled = false; refresh.isEnabled = false
        work = scope.launch {
            try {
                if (authorize) {
                    status.text = "Waiting for Google authorization…"
                    val permission = homeClient.requestPermissions()
                    if (permission.status != PermissionsResultStatus.SUCCESS) {
                        status.text = "Authorization not granted: " + permission.status
                        return@launch
                    }
                }
                status.text = "Checking granted access…"
                val permission = withTimeout(15000) {
                    homeClient.hasPermissions().first { it != PermissionsState.PERMISSIONS_STATE_UNINITIALIZED }
                }
                if (permission != PermissionsState.GRANTED) {
                    status.text = "No granted access. Use Authorize Google Home first."
                    return@launch
                }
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
                            textSize = 17f; setPadding(0,16,0,16)
                        })
                    }
                }
                val now = java.text.DateFormat.getDateTimeInstance().format(java.util.Date())
                status.text = if (relevant == 0) "No supported sensor/plug types exposed by the SDK. Check access and device compatibility."
                    else "$relevant supported devices · checked $now (SDK snapshot, not a sensor reporting timestamp)"
            } catch (e: TimeoutCancellationException) {
                status.text = "Google Home timed out. Check connectivity and try again."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status.text = "Google Home error: " + (e.message ?: e.javaClass.simpleName)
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
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}

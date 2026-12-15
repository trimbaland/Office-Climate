package com.officeclimate

import android.content.Context
import com.google.home.*
import com.google.home.matter.standard.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

internal object HomeDashboardStore {
    private fun prefs(c: Context) = c.getSharedPreferences("google_home_snapshot", Context.MODE_PRIVATE)
    fun enabled(c: Context) = prefs(c).getBoolean("enabled", false)
    fun enable(c: Context) { prefs(c).edit().putBoolean("enabled", true).apply() }
    fun json(c: Context): String = prefs(c).getString("snapshot", "{}") ?: "{}"
    fun save(c: Context, value: JSONObject) {
        prefs(c).edit().putString("snapshot", value.toString()).apply()
        // Dashboard WebView owns plan/simulation state; native values update its cache.
        val w = c.getSharedPreferences("widget", Context.MODE_PRIVATE)
        val checked = value.optLong("checkedAtMs", 0)
        if (value.optBoolean("ok") && checked > 0 && w.getString("source","") != "test") {
            val temp = if (value.isNull("temperature")) "—" else String.format(java.util.Locale.UK,"%.1f°C",value.optDouble("temperature"))
            val plug = value.optString("plug","unknown")
            val hum = if (value.isNull("humidity")) "—%" else String.format(java.util.Locale.UK,"%.0f%%",value.optDouble("humidity"))
            w.edit().putString("source","google").putString("value",temp)
                .putString("status",hum+" · plug "+plug).putLong("checked_at",checked)
                .putLong("saved_at",System.currentTimeMillis()).apply()
            ClimateWidget.refresh(c)
        }
    }
    fun failure(c: Context, reason: String) {
        val old = try { JSONObject(json(c)) } catch (_: Exception) { JSONObject() }
        old.put("error",reason).put("attemptAtMs",System.currentTimeMillis())
        prefs(c).edit().putString("snapshot",old.toString()).apply()
        val w = c.getSharedPreferences("widget",Context.MODE_PRIVATE)
        if(w.getString("source","")=="google"){
            w.edit().putString("status","Refresh failed").apply()
            ClimateWidget.refresh(c)
        }
    }
}
internal object OfficeReadOnly {
    private val lock = Mutex()
    private suspend fun <T> read(block: suspend () -> T): T? = try { withTimeout(7000) { block() } }
        catch (_: TimeoutCancellationException) { null }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
    suspend fun refresh(c: Context, client: HomeClient): JSONObject = lock.withLock {
        val devices = withTimeout(20000) { client.devices().list() }
        // Deliberate exact names verified by owner; never substitute another household device.
        val sensor = devices.filter { it.name == "TH06" && (it.has(TemperatureSensorDevice)||it.has(HumiditySensorDevice)) }.singleOrNull()
        val plug = devices.filter { it.name == "Office Heater" && it.has(OnOffPluginUnitDevice) }.singleOrNull()
        val temperature = sensor?.takeIf { it.has(TemperatureSensorDevice) }?.let { d -> read {
            d.type(TemperatureSensorDevice).first().standardTraits.temperatureMeasurement?.measuredValue?.toDouble()?.div(100.0)
        }}?.takeIf { it.isFinite() && it in -40.0..85.0 }
        val humidity = sensor?.takeIf { it.has(HumiditySensorDevice) }?.let { d -> read {
            d.type(HumiditySensorDevice).first().standardTraits.relativeHumidityMeasurement?.measuredValue?.toDouble()?.div(100.0)
        }}?.takeIf { it.isFinite() && it in 0.0..100.0 }
        val on = plug?.let { d -> read { d.type(OnOffPluginUnitDevice).first().standardTraits.onOff?.onOff } }
        val result = JSONObject().put("ok",temperature!=null||humidity!=null||on!=null)
            .put("source","google").put("unit","°C").put("temperature",temperature?:JSONObject.NULL)
            .put("humidity",humidity?:JSONObject.NULL).put("plug",when(on){true->"on";false->"off";null->"unknown"})
            .put("checkedAtMs",System.currentTimeMillis())
            .put("sensorMatched",sensor!=null).put("plugMatched",plug!=null)
        if (!result.optBoolean("ok")) { HomeDashboardStore.failure(c,"Office devices unavailable or names ambiguous"); return@withLock result }
        HomeDashboardStore.save(c,result); result
    }
}
class HomeDashboardSync(context: Context) {
    private val app = context.applicationContext
    private var job: Job? = null
    private val scope = CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    fun start() {
        if (job?.isActive==true) return
        job = scope.launch {
            while (isActive) {
                try {
                    val v = app.packageManager.getPackageInfo("com.google.android.gms",0).versionName.orEmpty().substringBefore(" ").split(".").mapNotNull { it.toIntOrNull() }
                    if (v.size<3 || v[0]*10000+v[1]*100+v[2]<264332 || SdkRuntimeProbe.missing()!=null) {
                        HomeDashboardStore.failure(app,"SDK compatibility check failed"); break
                    }
                    val client = OfficeHomeClient.get(app)
                    val permission = withTimeout(15000) { client.hasPermissions().first { it != PermissionsState.PERMISSIONS_STATE_UNINITIALIZED } }
                    if (permission != PermissionsState.GRANTED) { HomeDashboardStore.failure(app,"Google Home access not granted"); break }
                    HomeDashboardStore.enable(app)
                    OfficeReadOnly.refresh(app,client)
                } catch (_: TimeoutCancellationException) { HomeDashboardStore.failure(app,"Google Home refresh timed out") }
                  catch (e: CancellationException) { throw e }
                  catch (_: Exception) { HomeDashboardStore.failure(app,"Google Home refresh failed") }
                  catch (_: LinkageError) { HomeDashboardStore.failure(app,"SDK runtime compatibility error"); break }
                delay(60000)
            }
        }
    }
    fun stop() { job?.cancel(); job=null }
    fun refreshNow() { stop(); start() }
    fun destroy() { stop(); scope.cancel() }
    fun snapshot(): String = HomeDashboardStore.json(app)
}

package com.officeclimate

import android.content.Context
import com.google.home.*
import com.google.home.matter.standard.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import org.json.JSONArray

internal object HomeDashboardStore {
    private fun prefs(c: Context) = c.getSharedPreferences("google_home_snapshot", Context.MODE_PRIVATE)
    fun enabled(c: Context) = prefs(c).getBoolean("enabled", false)
    fun enable(c: Context) { prefs(c).edit().putBoolean("enabled", true).apply(); HomeBackground.ensure(c) }
    fun history(c: Context): String = prefs(c).getString("history", "[]") ?: "[]"
    @Synchronized fun clearHistory(c: Context) { prefs(c).edit().remove("history").commit() }
    fun json(c: Context): String = prefs(c).getString("snapshot", "{}") ?: "{}"
    @Synchronized fun save(c: Context, value: JSONObject) {
        val edit = prefs(c).edit().putString("snapshot", value.toString())
        val at = value.optLong("checkedAtMs",0)
        val t = value.optDouble("temperature",Double.NaN)
        if (value.optBoolean("ok") && at>0 && t.isFinite() && t in -40.0..85.0) {
            val old = try { JSONArray(history(c)) } catch (_: Exception) { JSONArray() }
            val previous = old.optJSONObject(old.length()-1)?.optLong("at",0) ?: 0
            if (previous == 0L || at-previous>=780000L) {
                val next = JSONArray()
                for (i in maxOf(0,old.length()-499) until old.length()) next.put(old.get(i))
                next.put(JSONObject().put("temp",t).put("hum",value.opt("humidity") ?: JSONObject.NULL)
                    .put("plug",value.optString("plug","unknown")).put("at",at).put("source","google").put("out",OutdoorWeather.current(c) ?: JSONObject.NULL))
                edit.putString("history",next.toString())
            }
        }
        edit.apply()
        EnergyLedger.record(c,value)
        updateWidget(c,value)
        ClimateProtection.evaluate(c)
        WatchNotifications.publish(c)
    }
    fun restoreWidget(c: Context) {
        val value = try { JSONObject(json(c)) } catch (_: Exception) { JSONObject() }
        if (value.optBoolean("ok")) updateWidget(c,value,true)
    }
    private fun updateWidget(c: Context, value: JSONObject, force: Boolean = false) {
        // Dashboard WebView owns plan/simulation state; native values update its cache.
        val w = c.getSharedPreferences("widget", Context.MODE_PRIVATE)
        val checked = value.optLong("checkedAtMs", 0)
        if (value.optBoolean("ok") && checked > 0 && (force || w.getString("source","") != "test")) {
            val temp = if (value.isNull("temperature")) "—" else String.format(java.util.Locale.UK,"%.1f°C",value.optDouble("temperature"))
            val plug = value.optString("plug","unknown")
            val hum = if (value.isNull("humidity")) "—%" else String.format(java.util.Locale.UK,"%.0f%%",value.optDouble("humidity"))
            w.edit().putString("source","google").putString("value",temp)
                .putString("status",if(value.has("error")) "Refresh failed" else hum+" · plug "+plug).putLong("checked_at",checked)
                .putLong("saved_at",System.currentTimeMillis()).apply()
            ClimateWidget.refresh(c)
        }
    }
    @Synchronized fun failure(c: Context, reason: String) {
        val old = try { JSONObject(json(c)) } catch (_: Exception) { JSONObject() }
        EnergyLedger.breakChain(c)
        old.put("error",reason).put("attemptAtMs",System.currentTimeMillis())
        prefs(c).edit().putString("snapshot",old.toString()).apply()
        ClimateProtection.evaluate(c)
        val w = c.getSharedPreferences("widget",Context.MODE_PRIVATE)
        if(w.getString("source","")=="google"){
            w.edit().putString("status","Refresh failed").apply()
            ClimateWidget.refresh(c)
        }
    }
}
internal object OfficeReadOnly {
    private val lock = Mutex()
    /** force: ask the devices for new values instead of accepting Google Home's cached ones. */
    suspend fun refresh(c: Context, client: HomeClient, force: Boolean = true): JSONObject = lock.withLock { coroutineScope {
        // Alongside the office readings, so it adds no waiting time.
        val weather = async(Dispatchers.IO) { OutdoorWeather.refresh(c) }
        val devices = withTimeout(20000) { client.devices().list() }
        // Deliberate exact names verified by owner; never substitute another household device.
        val sensor = devices.filter { it.name == "TH06" && (it.has(TemperatureSensorDevice)||it.has(HumiditySensorDevice)) }.singleOrNull()
        val plug = devices.filter { it.name == "Office Heater" && it.has(OnOffPluginUnitDevice) }.singleOrNull()
        // In parallel, so three slow devices cannot use up a background job's time limit.
        val temperatureRead = async { sensor?.takeIf { it.has(TemperatureSensorDevice) }?.let { d ->
            OfficeTraits.sample(d.type(TemperatureSensorDevice),force,{ it.standardTraits.temperatureMeasurement }) {
                it.standardTraits.temperatureMeasurement?.measuredValue?.toDouble()?.div(100.0) } } }
        val humidityRead = async { sensor?.takeIf { it.has(HumiditySensorDevice) }?.let { d ->
            OfficeTraits.sample(d.type(HumiditySensorDevice),force,{ it.standardTraits.relativeHumidityMeasurement }) {
                it.standardTraits.relativeHumidityMeasurement?.measuredValue?.toDouble()?.div(100.0) } } }
        val plugRead = async { plug?.let { d ->
            OfficeTraits.sample(d.type(OnOffPluginUnitDevice),force,{ it.standardTraits.onOff }) { it.standardTraits.onOff?.onOff } } }
        val temperatureSample = temperatureRead.await(); val humiditySample = humidityRead.await(); val plugSample = plugRead.await()
        val temperature = temperatureSample?.value?.takeIf { it.isFinite() && it in -40.0..85.0 }
        val humidity = humiditySample?.value?.takeIf { it.isFinite() && it in 0.0..100.0 }
        val on = plugSample?.value
        val result = JSONObject().put("ok",temperature!=null||humidity!=null||on!=null)
            .put("source","google").put("unit","°C").put("temperature",temperature?:JSONObject.NULL)
            .put("humidity",humidity?:JSONObject.NULL).put("plug",when(on){true->"on";false->"off";null->"unknown"})
            .put("checkedAtMs",System.currentTimeMillis())
            .put("sensorMatched",sensor!=null).put("plugMatched",plug!=null)
            .put("sensorOffline",temperatureSample?.offline==true).put("plugOffline",plugSample?.offline==true)
        weather.await()
        if (!result.optBoolean("ok")) { HomeDashboardStore.failure(c,"Office devices unavailable or names ambiguous"); return@coroutineScope result }
        HomeDashboardStore.save(c,result); result
    } }
}
class HomeDashboardSync(context: Context) {
    private val app = context.applicationContext
    private var job: Job? = null
    private val scope = CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    fun start() {
        if (job?.isActive==true) return
        job = scope.launch {
            var round = 0
            while (isActive) {
                try {
                    val v = app.packageManager.getPackageInfo("com.google.android.gms",0).versionName.orEmpty().substringBefore(" ").split(".").mapNotNull { it.toIntOrNull() }
                    if (v.size<3 || v[0]*10000+v[1]*100+v[2]<264332 || SdkRuntimeProbe.missing()!=null) {
                        HomeDashboardStore.failure(app,"SDK compatibility check failed"); break
                    }
                    val client = OfficeHomeClient.get(app)
                    val permission = withTimeout(15000) { client.hasPermissions().first { it != PermissionsState.PERMISSIONS_STATE_UNINITIALIZED } }
                    if (permission != PermissionsState.GRANTED) { HomeDashboardStore.failure(app,"Google Home access not granted"); delay(60000); continue }
                    HomeDashboardStore.enable(app)
                    // Forced reads cost sensor battery: on opening or pressing refresh, then every five minutes.
                    ManualHeat.finishIfDue(app,client)
                    OfficeReadOnly.refresh(app,client,force = round++ % 5 == 0)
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


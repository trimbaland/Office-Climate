package com.officeclimate

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.google.home.PermissionsState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject

/** Read-only, network constrained, OS scheduled. No alarms, wakelock loops, or device commands.
 * The 15-minute job is the main source; widget updates and taps request a single extra run. */
object HomeBackground {
    private const val JOB = 9016
    private const val ONCE = 9018
    private const val PERIOD = 15*60*1000L
    private const val FLEX = 5*60*1000L
    private fun prefs(c: Context) = c.getSharedPreferences("home_background",Context.MODE_PRIVATE)
    private fun scheduler(c: Context) = c.getSystemService(JobScheduler::class.java)
    fun allowed(c: Context) = prefs(c).getBoolean("allowed",true)
    fun setAllowed(c: Context, enabled: Boolean) {
        prefs(c).edit().putBoolean("allowed",enabled).apply()
        if(enabled) ensure(c) else { scheduler(c)?.cancel(JOB); scheduler(c)?.cancel(ONCE) }
    }
    fun ensure(c: Context) {
        if(!allowed(c) || !HomeDashboardStore.enabled(c)) return
        try {
            val s = scheduler(c) ?: return
            // Replace the job saved by older versions, which paused on low battery and bunched its runs.
            val pending = s.getPendingJob(JOB)
            if(pending!=null && !pending.isRequireBatteryNotLow && pending.flexMillis==FLEX) return
            val result = s.schedule(JobInfo.Builder(JOB,ComponentName(c,HomeRefreshJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .setPeriodic(PERIOD,FLEX)
                .build())
            prefs(c).edit().putBoolean("scheduleFailed",result!=JobScheduler.RESULT_SUCCESS).apply()
        } catch (_: Exception) { prefs(c).edit().putBoolean("scheduleFailed",true).apply() }
    }
    /** One run as soon as Android allows. Returns false when it could not be queued. */
    fun refreshSoon(c: Context): Boolean {
        if(!allowed(c) || !HomeDashboardStore.enabled(c)) return false
        return try {
            val s = scheduler(c) ?: return false
            if(s.getPendingJob(ONCE)!=null) return true
            fun job(urgent: Boolean) = JobInfo.Builder(ONCE,ComponentName(c,HomeRefreshJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .apply { if(urgent && android.os.Build.VERSION.SDK_INT>=31) setExpedited(true) }.build()
            s.schedule(job(true))==JobScheduler.RESULT_SUCCESS || s.schedule(job(false))==JobScheduler.RESULT_SUCCESS
        } catch (_: Exception) { false }
    }
    /** Called when Android redraws a widget: restore the schedule and catch up if it has fallen behind. */
    fun catchUp(c: Context) {
        ensure(c)
        val at = try { JSONObject(HomeDashboardStore.json(c)).optLong("checkedAtMs",0) } catch (_: Exception) { 0L }
        if(System.currentTimeMillis()-at>20*60*1000L) refreshSoon(c)
    }
    fun status(c: Context): String {
        val p=prefs(c)
        val unrestricted=c.getSystemService(android.os.PowerManager::class.java)?.isIgnoringBatteryOptimizations(c.packageName)==true
        val restricted=c.getSystemService(android.app.ActivityManager::class.java)?.isBackgroundRestricted==true
        return JSONObject().put("unrestricted",unrestricted).put("restricted",restricted).put("enabled",allowed(c))
            .put("scheduled",scheduler(c)?.getPendingJob(JOB)!=null)
            .put("scheduleFailed",p.getBoolean("scheduleFailed",false))
            .put("lastAttempt",p.getLong("lastAttempt",0))
            .put("lastSuccess",p.getLong("lastSuccess",0))
            .put("result",p.getString("result","Not run yet")).toString()
    }
    internal fun attempted(c: Context) { prefs(c).edit().putLong("lastAttempt",System.currentTimeMillis()).apply() }
    internal fun completed(c: Context, ok: Boolean, message: String) {
        val e=prefs(c).edit().putString("result",message)
        if(ok)e.putLong("lastSuccess",System.currentTimeMillis())
        e.apply()
    }
}
class HomeRefreshJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob()+Dispatchers.Main)
    private var active: Job? = null
    private var current: JobParameters? = null
    override fun onStartJob(params: JobParameters): Boolean {
        if(!HomeBackground.allowed(this) || !HomeDashboardStore.enabled(this)) return false
        if(active?.isActive==true) return false
        current=params
        active=scope.launch {
            HomeBackground.attempted(this@HomeRefreshJob)
            try {
                withTimeout(65000) {
                    val c=applicationContext
                    val v=c.packageManager.getPackageInfo("com.google.android.gms",0).versionName.orEmpty().substringBefore(" ").split(".").mapNotNull { it.toIntOrNull() }
                    if(v.size<3 || v[0]*10000+v[1]*100+v[2]<264332 || SdkRuntimeProbe.missing()!=null) {
                        fail("SDK compatibility check failed");return@withTimeout
                    }
                    val client=OfficeHomeClient.get(c)
                    val permission=withTimeout(15000){client.hasPermissions().first{it!=PermissionsState.PERMISSIONS_STATE_UNINITIALIZED}}
                    if(permission!=PermissionsState.GRANTED){fail("Google Home access not granted");return@withTimeout}
                    if(!HomeBackground.allowed(c)) return@withTimeout
                    ManualHeat.finishIfDue(c,client)
                    val snapshot=OfficeReadOnly.refresh(c,client)
                    val ok=snapshot.optBoolean("ok")
                    HomeBackground.completed(c,ok,if(ok)"Background snapshot saved" else "Office devices unavailable")
                }
            } catch (_: TimeoutCancellationException) { fail("Background refresh timed out") }
              catch (e: CancellationException) { throw e }
              catch (_: Exception) { fail("Background refresh failed") }
              catch (_: LinkageError) { fail("SDK runtime compatibility error") }
            finally {
                if(current===params){current=null;jobFinished(params,false)}
            }
        }
        return true
    }
    private fun fail(reason: String){
        HomeBackground.completed(this,false,reason)
        HomeDashboardStore.failure(this,reason)
    }
    override fun onStopJob(params: JobParameters): Boolean {
        if(current!==params) return false
        current=null;active?.cancel();active=null
        HomeBackground.completed(this,false,"Android stopped the background check early")
        return false // next periodic execution remains scheduled
    }
    override fun onDestroy(){current=null;scope.cancel();super.onDestroy()}
}

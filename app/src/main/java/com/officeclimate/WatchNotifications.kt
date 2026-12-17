package com.officeclimate

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.google.home.PermissionsState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/** Standard phone notifications bridged by Wear OS. No watch APK and no device commands. */
object WatchNotifications {
    private const val CHANNEL="office_watch_status"
    private const val ID=9020
    private const val JOB=9021
    private const val REFRESH="com.officeclimate.WATCH_REFRESH"
    private const val HOUR=3600000L
    private fun prefs(c:Context)=c.getSharedPreferences("office_watch",Context.MODE_PRIVATE)
    private fun manager(c:Context)=c.getSystemService(NotificationManager::class.java)
    private fun permitted(c:Context):Boolean =
        (Build.VERSION.SDK_INT<33 || c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED) &&
        manager(c)?.areNotificationsEnabled()==true
    fun status(c:Context):String {
        val m=manager(c)
        return JSONObject().put("enabled",prefs(c).getBoolean("enabled",false))
            .put("permitted",permitted(c))
            .put("channelBlocked",m?.getNotificationChannel(CHANNEL)?.importance==NotificationManager.IMPORTANCE_NONE)
            .put("lastPosted",prefs(c).getLong("lastPosted",0L)).toString()
    }
    @Synchronized fun setEnabled(c:Context,enabled:Boolean) {
        prefs(c).edit().putBoolean("enabled",enabled).apply()
        if(!enabled)manager(c)?.cancel(ID)
    }
    private fun raw(c:Context)=try{JSONObject(HomeDashboardStore.json(c))}catch(_:Exception){JSONObject()}
    private fun validTemp(r:JSONObject)=r.optDouble("temperature",Double.NaN).takeIf{it.isFinite()&&it in -40.0..85.0}
    private fun validHumidity(r:JSONObject)=r.optDouble("humidity",Double.NaN).takeIf{it.isFinite()&&it in 0.0..100.0}
    private fun fresh(r:JSONObject,now:Long):Boolean {
        val at=r.optLong("checkedAtMs",0L)
        return r.optBoolean("ok")&&!r.has("error")&&at>0&&at<=now+60000L&&now-at<=15*60*1000L
    }
    private fun time(at:Long)=if(at>0)SimpleDateFormat("dd MMM HH:mm",Locale.UK).format(Date(at)) else "unknown"
    private fun values(r:JSONObject):String {
        val t=validTemp(r)?.let{String.format(Locale.UK,"%.1f°C",it)}?:"Temperature unavailable"
        val h=validHumidity(r)?.let{String.format(Locale.UK,"%.0f%% humidity",it)}?:"Humidity unavailable"
        val plug=when(r.optString("plug")){"on"->"Plug on";"off"->"Plug off";else->"Plug unknown"}
        return "$t · $h · $plug"
    }
    internal fun readingDetails(c:Context):String {
        val r=raw(c);val now=System.currentTimeMillis();val at=r.optLong("checkedAtMs",0L)
        return if(at<=0)"No Google Home reading yet." else values(r)+"\n"+(if(fresh(r,now))"Checked " else "Last cached reading ")+time(at)
    }
    internal fun addWearRefresh(c:Context,b:Notification.Builder):Notification.Builder {
        val intent=Intent(c,WatchRefreshReceiver::class.java).setAction(REFRESH)
        val pending=PendingIntent.getBroadcast(c,9021,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val action=Notification.Action.Builder(android.R.drawable.ic_popup_sync,"Refresh reading",pending).build()
        // Phone actions and wearable actions are separate. Both call the same read-only receiver.
        return b.setLocalOnly(false).setOngoing(false).addAction(action)
            .extend(Notification.WearableExtender().addAction(action))
    }
    @Synchronized fun publish(c:Context,force:Boolean=false,extra:String?=null) {
        try {
            val p=prefs(c);if(!force&&!p.getBoolean("enabled",false))return
            if(!permitted(c))return
            val r=raw(c);val now=System.currentTimeMillis();val at=r.optLong("checkedAtMs",0L)
            val fresh=fresh(r,now);val t=validTemp(r);val h=validHumidity(r);val plug=r.optString("plug","unknown")
            if(!force){
                if(!fresh||t==null)return
                val last=p.getLong("lastPosted",0L)
                if(last>0&&now>=last&&now-last<HOUR)return
                val previous=p.getFloat("lastTemp",Float.NaN).toDouble()
                val previousHumidity=p.getFloat("lastHum",Float.NaN).toDouble()
                val changed=last==0L||!previous.isFinite()||abs(t-previous)>=2.0||
                    (plug in listOf("on","off")&&plug!=p.getString("lastPlug","unknown"))||
                    (h!=null&&previousHumidity.isFinite()&&abs(h-previousHumidity)>=10.0)
                if(!changed)return
            }
            val m=manager(c)?:return
            m.createNotificationChannel(NotificationChannel(CHANNEL,"Office climate updates",NotificationManager.IMPORTANCE_DEFAULT).apply{
                description="Optional office readings for phone and paired watch. Significant changes only, at most hourly."
                enableVibration(false)
            })
            if(m.getNotificationChannel(CHANNEL)?.importance==NotificationManager.IMPORTANCE_NONE)return
            val title=if(at<=0)"Office · waiting for reading" else if(!fresh)"Office · cached reading" else if(t==null)"Office · temperature unavailable" else String.format(Locale.UK,"Office · %.1f°C",t)
            val compact=if(at<=0)"No Google Home reading yet" else values(r)
            val detail=readingDetails(c)+(extra?.let{"\n"+it}?:"")
            val open=PendingIntent.getActivity(c,9020,Intent(c,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val b=Notification.Builder(c,CHANNEL).setSmallIcon(R.drawable.ic_climate)
                .setContentTitle(title).setContentText(compact).setStyle(Notification.BigTextStyle().bigText(detail))
                .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE).setTimeoutAfter(2*HOUR)
            addWearRefresh(c,b)
            m.notify(ID,b.build())
            if(fresh&&t!=null)p.edit().putLong("lastPosted",now).putFloat("lastTemp",t.toFloat())
                .putFloat("lastHum",h?.toFloat()?:Float.NaN).putString("lastPlug",plug).apply()
        }catch(_:Exception){}
    }
    fun requestRefresh(c:Context):Boolean {
        if(!permitted(c))return false
        if(!HomeDashboardStore.enabled(c)){publish(c,true,"Connect Google Home on your phone first.");return false}
        return try{
            val scheduler=c.getSystemService(JobScheduler::class.java)?:return false
            if(scheduler.getPendingJob(JOB)!=null)return true
            val result=scheduler.schedule(JobInfo.Builder(JOB,ComponentName(c,WatchRefreshJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setOverrideDeadline(60000L).build())
            if(result!=JobScheduler.RESULT_SUCCESS)publish(c,true,"Refresh could not be queued.")
            result==JobScheduler.RESULT_SUCCESS
        }catch(_:Exception){publish(c,true,"Refresh could not be queued.");false}
    }
    internal fun receive(c:Context,intent:Intent){if(intent.action==REFRESH)requestRefresh(c)}
}
class WatchRefreshReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){WatchNotifications.receive(context,intent)}
}
class WatchRefreshJob:JobService(){
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
    private var active:Job?=null
    private var current:JobParameters?=null
    override fun onStartJob(params:JobParameters):Boolean{
        if(active?.isActive==true)return false
        current=params
        active=scope.launch{
            var result="Refresh completed"
            try{
                withTimeout(65000){
                    val c=applicationContext
                    require(HomeDashboardStore.enabled(c)){"Google Home is not connected"}
                    val v=c.packageManager.getPackageInfo("com.google.android.gms",0).versionName.orEmpty().substringBefore(" ").split(".").mapNotNull{it.toIntOrNull()}
                    require(v.size>=3&&v[0]*10000+v[1]*100+v[2]>=264332&&SdkRuntimeProbe.missing()==null){"SDK compatibility check failed"}
                    val client=OfficeHomeClient.get(c)
                    val permission=withTimeout(15000){client.hasPermissions().first{it!=PermissionsState.PERMISSIONS_STATE_UNINITIALIZED}}
                    require(permission==PermissionsState.GRANTED){"Google Home access not granted"}
                    val snapshot=OfficeReadOnly.refresh(c,client)
                    if(!snapshot.optBoolean("ok"))result="Office devices unavailable"
                }
            }catch(_:TimeoutCancellationException){result="Refresh timed out";HomeDashboardStore.failure(this@WatchRefreshJob,result)}
             catch(e:CancellationException){throw e}
             catch(_:Exception){result="Refresh unavailable";HomeDashboardStore.failure(this@WatchRefreshJob,result)}
             catch(_:LinkageError){result="SDK compatibility error";HomeDashboardStore.failure(this@WatchRefreshJob,result)}
            finally{
                if(current===params){WatchNotifications.publish(this@WatchRefreshJob,true,result);current=null;jobFinished(params,false)}
            }
        }
        return true
    }
    override fun onStopJob(params:JobParameters):Boolean{current=null;active?.cancel();active=null;return false}
    override fun onDestroy(){current=null;scope.cancel();super.onDestroy()}
}

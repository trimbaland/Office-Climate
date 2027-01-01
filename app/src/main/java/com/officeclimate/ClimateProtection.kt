package com.officeclimate

import android.content.Context
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import org.json.JSONObject
import kotlin.math.ln

/** Warnings only. Does not switch devices. */
object ClimateProtection {
    private fun prefs(c:Context)=c.getSharedPreferences("climate_protection",Context.MODE_PRIVATE)
    fun minimum(c:Context)=prefs(c).getFloat("min",12f).toDouble()
    fun setMinimum(c:Context,value:Double){if(value.isFinite()&&value in 8.0..16.0)prefs(c).edit().putFloat("min",value.toFloat()).apply()}
    fun status(c:Context):String {
        val raw=try{JSONObject(HomeDashboardStore.json(c))}catch(_:Exception){JSONObject()}
        val t=raw.optDouble("temperature",Double.NaN);val h=raw.optDouble("humidity",Double.NaN)
        val threshold=minimum(c);val checked=raw.optLong("checkedAtMs",0)
        val stale=checked<=0L || System.currentTimeMillis()-checked>45*60*1000L || checked>System.currentTimeMillis()+60000L || raw.has("error")
        val sensorMissing=!t.isFinite() || !h.isFinite()
        val dew=if(t.isFinite()&&h.isFinite()&&h>0&&h<=100){val g=ln(h/100)+17.62*t/(243.12+t);243.12*g/(17.62-g)}else Double.NaN
        val routine=c.getSharedPreferences("routine_cloud_v1",Context.MODE_PRIVATE)
        val holiday=routine.getBoolean("holidayConfirmed",false)
        val holidayCheckedAt=routine.getLong("holidayCheckedAt",0L)
        return JSONObject().put("minimum",threshold).put("stale",stale).put("holidayConfirmed",holiday)
            .put("holidayRequested",routine.getBoolean("holidayRequested",false)).put("sensorOffline",raw.optBoolean("sensorOffline"))
            .put("manual",ManualHeat.active(c)).put("holidayCheckedAt",holidayCheckedAt).put("sensorMissing",sensorMissing)
            .put("cloudMode",routine.getString("cloudMode","unknown")).put("cloudCheckedAt",routine.getLong("cloudCheckedAt",0L))
            .put("verifiedPlan",if(routine.getString("cloudMode","unknown")=="work")try{JSONObject(routine.getString("verifiedPlan","{}")?:"{}") }catch(_:Exception){JSONObject.NULL}else JSONObject.NULL)
            .put("cold",!stale&&t.isFinite()&&t<threshold).put("critical",!stale&&t.isFinite()&&t<5)
            .put("humid",!stale&&h.isFinite()&&h>=70).put("dew",if(!stale&&dew.isFinite())dew else JSONObject.NULL)
            .put("plugOn",!stale&&raw.optString("plug")=="on").toString()
    }
    fun evaluate(c:Context){
        val s=JSONObject(status(c));val p=prefs(c)
        val now=System.currentTimeMillis()
        // A schedule may have switched it on again since, and has its own shutoffs.
        val late=ManualHeat.overdue(c)&&s.optBoolean("plugOn")&&s.optString("cloudMode")!="work"
        val warning=when{
            s.optBoolean("stale")->"Office sensor readings unavailable or old"
            s.optBoolean("critical")->"Office temperature below 5°C"
            late->"Heater plug is still on after its timer ended"
            s.optBoolean("holidayConfirmed")&&s.optBoolean("plugOn")&&!s.optBoolean("manual")->"Plug is on after app rules were last confirmed disabled"
            s.optBoolean("sensorMissing")->"Office temperature or humidity reading unavailable"
            s.optBoolean("cold")->"Office temperature below "+minimum(c)+"°C"
            s.optBoolean("humid")->"Office humidity at or above 70%"
            else->""
        }
        if(warning.isEmpty()){p.edit().remove("warning").remove("first").apply();return}
        val previous=p.getString("warning","")
        val first=if(previous==warning)p.getLong("first",now) else now
        p.edit().putString("warning",warning).putLong("first",first).apply()
        val urgent=late||s.optBoolean("critical")||s.optBoolean("holidayConfirmed")&&s.optBoolean("plugOn")
        if(!urgent && now-first<30*60*1000L)return
        if(now-p.getLong("notified",0)<60*60*1000L && p.getString("lastSent","")==warning)return
        if(Build.VERSION.SDK_INT>=33 && c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)return
        try {
            val manager=c.getSystemService(NotificationManager::class.java)?:return
            if(!manager.areNotificationsEnabled())return
            manager.createNotificationChannel(NotificationChannel("climate_protection","Office climate warnings",NotificationManager.IMPORTANCE_DEFAULT))
            val open=PendingIntent.getActivity(c,101,Intent(c,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val alert=Notification.Builder(c,"climate_protection").setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle("Office Climate").setContentText(warning).setStyle(Notification.BigTextStyle().bigText(warning+"\n"+WatchNotifications.readingDetails(c)+"\nCheck your office. Monitoring alert, not a safety interlock.")).setContentIntent(open).setAutoCancel(true)
            manager.notify(9017,WatchNotifications.addWearRefresh(c,alert).build())
            p.edit().putLong("notified",now).putString("lastSent",warning).apply()
        }catch(_:Exception){}
    }
}

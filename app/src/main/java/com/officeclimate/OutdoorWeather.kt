package com.officeclimate

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** Outdoor temperature for a town you choose, from Open-Meteo (no key, non-commercial use).
 * Uses the office's town rather than the phone's location, so it is right when you are away. */
object OutdoorWeather {
    private const val FRESH=10*60*1000L
    private const val OLD=3*60*60*1000L
    private fun prefs(c:Context)=c.getSharedPreferences("outdoor_weather",Context.MODE_PRIVATE)
    private fun raw(c:Context)=try{JSONObject(prefs(c).getString("data","{}")?:"{}")}catch(_:Exception){JSONObject()}
    private fun get(address:String):JSONObject {
        val c=URL(address).openConnection() as HttpURLConnection
        try{
            c.connectTimeout=6000;c.readTimeout=6000;c.instanceFollowRedirects=false
            c.setRequestProperty("Accept","application/json")
            if(c.responseCode!=200)throw java.io.IOException("HTTP "+c.responseCode)
            val out=java.io.ByteArrayOutputStream();val b=ByteArray(4096)
            c.inputStream.use{while(true){val n=it.read(b);if(n<0)break;out.write(b,0,n);if(out.size()>262144)throw java.io.IOException("Response too large")}}
            return JSONObject(String(out.toByteArray(),Charsets.UTF_8))
        }finally{c.disconnect()}
    }
    /** Blocking. Returns {places:[{name,lat,lon}]} or {error}. */
    fun search(text:String):String = try{
        val found=get("https://geocoding-api.open-meteo.com/v1/search?count=6&language=en&format=json&name="+URLEncoder.encode(text.trim().take(80),"UTF-8")).optJSONArray("results")?:JSONArray()
        val places=JSONArray()
        for(i in 0 until found.length()){
            val r=found.optJSONObject(i)?:continue
            val lat=r.optDouble("latitude",Double.NaN);val lon=r.optDouble("longitude",Double.NaN)
            if(!valid(lat,lon))continue
            val name=listOf("name","admin2","admin1","country").map{r.optString(it,"")}.filter{it.isNotBlank()}.distinct().joinToString(", ")
            places.put(JSONObject().put("name",name).put("lat",lat).put("lon",lon))
        }
        JSONObject().put("places",places).toString()
    }catch(e:Exception){
        val answered=e.message.orEmpty().startsWith("HTTP ")
        JSONObject().put("error",if(answered)"The weather service is busy or unavailable. Try again later." else "Could not search. Check your connection and try again.")
            .put("detail",e.javaClass.simpleName+": "+e.message.orEmpty().take(120)).toString()
    }
    private fun valid(lat:Double,lon:Double)=lat.isFinite()&&lon.isFinite()&&lat in -90.0..90.0&&lon in -180.0..180.0
    @Synchronized fun setPlace(c:Context,name:String,lat:Double,lon:Double):Boolean {
        if(!valid(lat,lon)||name.isBlank())return false
        prefs(c).edit().putString("data",JSONObject().put("place",name.take(120)).put("lat",lat).put("lon",lon).toString()).apply()
        return true
    }
    @Synchronized fun clear(c:Context){prefs(c).edit().remove("data").apply()}
    /** Blocking. Never throws: weather must not interrupt office readings. */
    fun refresh(c:Context) {
        val start=raw(c);val lat=start.optDouble("lat",Double.NaN);val lon=start.optDouble("lon",Double.NaN)
        if(!valid(lat,lon))return
        val age=System.currentTimeMillis()-start.optLong("fetchedAt",0L)
        if(age in 0L until FRESH)return
        try{
            // Two decimals is about 1 km: enough for weather, no more precise than needed.
            val now=get(String.format(Locale.US,"https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f&current=temperature_2m,apparent_temperature,weather_code&timeformat=unixtime",lat,lon)).optJSONObject("current")?:return
            val t=now.optDouble("temperature_2m",Double.NaN)
            if(!t.isFinite()||t !in -90.0..60.0)return
            store(c,lat,lon,t,now.optDouble("apparent_temperature",Double.NaN),now.optInt("weather_code",-1))
        }catch(_:Exception){}
    }
    @Synchronized private fun store(c:Context,lat:Double,lon:Double,t:Double,feels:Double,code:Int){
        val o=raw(c)
        // The town may have changed while the request was running.
        if(o.optDouble("lat",Double.NaN)!=lat||o.optDouble("lon",Double.NaN)!=lon)return
        o.put("temperature",t).put("code",code).put("fetchedAt",System.currentTimeMillis())
        if(feels.isFinite())o.put("feels",feels) else o.remove("feels")
        prefs(c).edit().putString("data",o.toString()).apply()
    }
    /** Null when no town is set or the last value is more than three hours old. */
    fun current(c:Context):Double? {
        val o=raw(c);val age=System.currentTimeMillis()-o.optLong("fetchedAt",0L)
        return o.optDouble("temperature",Double.NaN).takeIf{it.isFinite()&&age in 0L..OLD}
    }
    fun label(c:Context):String=current(c)?.let{"Outside "+String.format(Locale.UK,"%.0f°",it).replace("-0°","0°")}?:""
    fun status(c:Context):String {
        val o=raw(c);val out=JSONObject().put("place",o.optString("place","")).put("fetchedAt",o.optLong("fetchedAt",0L))
        current(c)?.let{out.put("temperature",it).put("code",o.optInt("code",-1));if(o.has("feels"))out.put("feels",o.optDouble("feels"))}
        return out.toString()
    }
}

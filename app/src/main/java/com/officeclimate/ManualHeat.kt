package com.officeclimate

import android.content.Context
import com.google.home.*
import com.google.home.automation.*
import com.google.home.google.Time
import com.google.home.matter.standard.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import org.json.JSONObject
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID

/** Heater on and off from the app.
 * On is always timed: Google Home holds a confirmed switch-off rule before the plug is switched
 * on, so the heater stops even if this phone is off. The schedule's own shutoff rules stay on. */
object ManualHeat {
    private const val TIMER="Office Climate · Heater timer"
    private const val MARKER="Office Climate heater timer, switch-off only | "
    private val LENGTHS=setOf(30,60,120)
    // Outlives the screen: leaving the app must not stop halfway through.
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val lock=Mutex()
    private fun prefs(c:Context)=c.getSharedPreferences("manual_heat",Context.MODE_PRIVATE)
    private fun routine(c:Context)=c.getSharedPreferences("routine_cloud_v1",Context.MODE_PRIVATE)
    private fun until(c:Context)=prefs(c).getLong("until",0L)
    fun active(c:Context)=until(c)>System.currentTimeMillis()
    /** The timer should have switched the plug off by now. */
    fun overdue(c:Context)=prefs(c).getLong("fireAt",0L).let{it>0L&&until(c)>0L&&System.currentTimeMillis()>it+3*60*1000L}
    fun status(c:Context):String=JSONObject().put("until",if(active(c))until(c) else 0L).put("busy",lock.isLocked).toString()
    /** Something else switched the plug off. The leftover timer is removed at the next refresh. */
    fun cleared(c:Context){prefs(c).edit().putLong("until",0L).putLong("fireAt",0L).commit()}

    /** minutes 0 is off. done receives {ok, message, restart}. */
    fun request(context:Context,minutes:Int,done:(String)->Unit) {
        val c=context.applicationContext
        if(minutes!=0&&minutes !in LENGTHS)return
        if(!lock.tryLock()){done(JSONObject().put("ok",false).put("message","Still working on the last request.").toString());return}
        scope.launch{
            val result=JSONObject()
            try{
                withTimeout(120000){
                    val client=OfficeHomeClient.get(c)
                    val permission=withTimeout(15000){client.hasPermissions().first{it!=PermissionsState.PERMISSIONS_STATE_UNINITIALIZED}}
                    check(permission==PermissionsState.GRANTED){"Connect Google Home in Settings first."}
                    val home=OfficePlug.home(client)
                    val plug=OfficePlug.find(home)?:error("Could not find the Office Heater plug in Google Home.")
                    if(minutes==0)turnOff(c,home,plug,result) else result.put("message",turnOn(c,home,plug,minutes))
                    result.put("ok",true)
                    try{OfficeReadOnly.refresh(c,client)}catch(e:CancellationException){if(e !is TimeoutCancellationException)throw e}catch(_:Exception){}
                }
            }catch(e:Throwable){
                if(!result.optBoolean("ok")){
                    val why=if(e is IllegalStateException&&e !is CancellationException)e.message else null
                    result.put("ok",false).put("message",why?:if(minutes==0)"Google Home did not respond, so the heater may still be on. Switch it off at the plug." else "Google Home did not respond, so the heater may not have been switched on. Check it before trying again.")
                }
            }finally{lock.unlock()}
            done(result.toString())
        }
    }

    private suspend fun turnOn(c:Context,home:Structure,plug:HomeDevice,minutes:Int):String {
        val now=ZonedDateTime.now(HOME_ZONE)
        // Clock rules run on the minute, so round up rather than cut the time short.
        val fire=now.plusMinutes(minutes.toLong()).plusSeconds(59).truncatedTo(ChronoUnit.MINUTES)
        val marker=MARKER+UUID.randomUUID()
        val made=try{
            val draft=automation {
                name=TIMER;description=marker;isActive=false
                sequential {
                    starter<_>(home,Time.ScheduledTimeEvent){parameter(Time.ScheduledTimeEvent.clockTime(fire.toLocalTime()))}
                    action(plug,OnOffPluginUnitDevice){command(OnOff.off())}
                }
            }
            prefs(c).edit().putBoolean("rule",true).commit()
            val created=withTimeout(20000){home.createAutomation(draft)}
            val valid=withTimeout(20000){home.automations().first{all->all.any{it.id==created.id&&it.isValid}}}.single{it.id==created.id}
            valid.update{isActive=true}
            withTimeout(20000){home.automations().first{all->all.any{it.id==created.id&&it.isActive&&it.isValid}}}
            created.id
        }catch(e:Throwable){
            currentCoroutineContext().ensureActive()
            withContext(NonCancellable){if(until(c)==0L)attemptRemoval(c,home,null)}
            throw IllegalStateException("Could not set the automatic switch-off, so the heater was not turned on. Try again.")
        }
        val schedule=plan(c)
        // The schedule's finish time switches off every day, so a later time would be untrue.
        val finish=schedule?.let{now.with(it.finishes)}?.takeIf{it.isAfter(now)&&it.isBefore(fire)}
        val end=finish?:fire
        prefs(c).edit().putLong("until",end.toInstant().toEpochMilli()).putLong("fireAt",fire.toInstant().toEpochMilli()).commit()
        attemptRemoval(c,home,made)
        if(!OfficePlug.switchOn(plug)){
            if(OfficePlug.switchOff(plug)){cleared(c);attemptRemoval(c,home,null);error("The plug did not confirm it was on, so it was switched off again. Check it is online and try again.")}
            error("The plug is not responding, so the heater may be on. Check it now.")
        }
        val at=String.format(Locale.UK,"%02d:%02d",end.hour,end.minute)
        val limit=schedule?.let{" It will stop sooner if the room reaches "+String.format(Locale.UK,"%.1f",it.high/100.0)+"°C, the limit in your schedule."}.orEmpty()
        return (if(finish!=null)"Heater is on. Your schedule switches it off at $at." else "Heater is on. It switches off at $at.")+limit
    }

    private suspend fun turnOff(c:Context,home:Structure,plug:HomeDevice,result:JSONObject) {
        check(OfficePlug.switchOff(plug)){"The plug could not be confirmed off. Switch the heater off at the plug now."}
        cleared(c)
        attemptRemoval(c,home,null)
        val now=ZonedDateTime.now(HOME_ZONE);val p=plan(c)
        val restart=p!=null&&now.dayOfWeek.value-1 in p.days&&!now.toLocalTime().isBefore(p.begins)&&now.toLocalTime().isBefore(p.finishes)
        result.put("restart",restart).put("message",if(restart)"Heater is off, but your schedule can switch it back on today." else "Heater is off.")
    }

    /** The active schedule, when the last cloud check confirmed one. */
    private fun plan(c:Context):RoutinePlan?=if(routine(c).getString("cloudMode","unknown")!="work")null else
        try{RoutinePlan.parse(routine(c).getString("verifiedPlan",null)?:"")}catch(_:Exception){null}

    private suspend fun attemptRemoval(c:Context,home:Structure,keep:Id?) {
        try{
            withTimeout(20000){
                for(rule in home.automations().first().filter{it.name==TIMER&&it.description.orEmpty().startsWith(MARKER)&&it.id!=keep})home.deleteAutomation(rule.id)
            }
            if(keep==null)prefs(c).edit().putBoolean("rule",false).commit()
        }catch(e:TimeoutCancellationException){}catch(e:CancellationException){throw e}catch(_:Exception){}
    }

    /** Runs with each reading. Clock rules repeat daily, so a used timer must be removed. It also
     * switches the plug off if the timer did not and no schedule is there to do it. */
    suspend fun finishIfDue(c:Context,client:HomeClient) {
        val p=prefs(c)
        if(!p.getBoolean("rule",false)||System.currentTimeMillis()<p.getLong("fireAt",0L)+60000L||!lock.tryLock())return
        try{
            withTimeout(45000){
                val home=OfficePlug.home(client)
                if(until(c)>0L&&plan(c)==null){
                    val plug=OfficePlug.find(home)?:return@withTimeout
                    // Keep the record on failure: the next reading tries again and a warning is sent.
                    if(OfficePlug.isOn(plug)!=false&&!OfficePlug.switchOff(plug))return@withTimeout
                }
                cleared(c)
                attemptRemoval(c,home,null)
            }
        }catch(e:TimeoutCancellationException){}catch(e:CancellationException){throw e}catch(_:Exception){}
        finally{lock.unlock()}
    }
}

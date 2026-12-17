package com.officeclimate

import android.app.AlertDialog
import android.os.Bundle
import android.widget.*
import android.view.View
import androidx.activity.ComponentActivity
import com.google.home.*
import com.google.home.automation.*
import com.google.home.google.Time
import com.google.home.google.Time.Companion.currentTime
import com.google.home.google.Time.Companion.dayOfWeek
import com.google.home.matter.standard.*
import com.google.home.matter.standard.TemperatureMeasurement.Companion.measuredValue
import com.google.home.matter.standard.OnOff.Companion.on
import com.google.home.matter.standard.OnOff.Companion.off
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.time.LocalTime
import java.time.DayOfWeek
import java.util.UUID
import java.util.Locale
import kotlin.math.roundToInt
import org.json.JSONObject

/** All graphs created inactive. Explicit work-schedule activation only after
 * cloud validation. Cold heating drafts remain inactive; monitoring continues.
 * Never send an immediate ON command. External safety controls are required.
 */
internal data class RoutinePlan(val target: Double,val start: Int,val end: Int,val days: List<Int>,val minimum: Double=12.0) {
    init { require(target.isFinite() && target in 16.0..22.0 && start in 0..1438 && end in 1..1439 && start<end && days.isNotEmpty() && days.all{it in 0..6} && days.distinct().size==days.size && minimum.isFinite() && minimum in 8.0..16.0 && minimum+1.0<target-.5) }
    val low = ((target-.5)*100).roundToInt()
    val high = ((target+.2)*100).roundToInt()
    val frostLow=(minimum*100).roundToInt().toShort()
    val frostHigh=((minimum+1.0)*100).roundToInt().toShort()
    val begins: LocalTime get()=LocalTime.of(start/60,start%60)
    val finishes: LocalTime get()=LocalTime.of(end/60,end%60)
    // Google's between is inclusive. Exclude the scheduled end second from the work window.
    val lastWorkingSecond: LocalTime get()=finishes.minusSeconds(1)
    fun json()=JSONObject().put("target",target).put("start",start).put("end",end).put("days",org.json.JSONArray(days)).put("minimum",minimum).toString()
    companion object {
        fun parse(raw: String): RoutinePlan {
            val o=JSONObject(raw);val a=o.getJSONArray("days")
            return RoutinePlan(o.getDouble("target"),o.getInt("start"),o.getInt("end"),(0 until a.length()).map{a.getInt(it)},o.optDouble("minimum",12.0))
        }
        val default=RoutinePlan(19.0,495,1050,listOf(0,1,2,3))
    }
}
private const val PREFIX="Office Climate test"
private const val LAMP_TEST="Office Climate test · Supervised lamp shutoff"
private fun lampMarker(owner:String)="Office Climate temporary OFF-only lamp test | $owner | "
private val RULES=listOf("Low temperature","Start of day","High temperature","End of day","Cold protection low","Cold protection high")
private val WORK_RULES=RULES.take(4).map{"$PREFIX · $it"}.toSet()
private val ON_RULES=listOf(RULES[0],RULES[1],RULES[4]).map{"$PREFIX · $it"}.toSet()
private fun description(token:String,rule:String,p:RoutinePlan) =
    "Office Climate disabled lamp-test draft | $token | $rule | "+p.json()+" | work-v120"

private fun drafts(structure:Structure,sensor:HomeDevice,plug:HomeDevice,p:RoutinePlan,token:String):List<DraftAutomation> {
    // Matter measuredValue is in hundredths of a Celsius degree.
    return listOf(
        automation {
            name="$PREFIX · "+RULES[0]; description=description(token,RULES[0],p); isActive=false
            sequential {
                val t=starter<_>(sensor,TemperatureSensorDevice,TemperatureMeasurement)
                val clock=stateReader<_>(structure,Time)
                condition {
                    val day=p.days.map{clock.dayOfWeek equals DayOfWeek.of(it+1)}.reduce{a,b->a or b}
                    expression=(t.measuredValue lessThan p.low.toShort()) and day and
                        clock.currentTime.between(p.begins,p.lastWorkingSecond)
                }
                action(plug,OnOffPluginUnitDevice){command(OnOff.on())}
            }
        },
        automation {
            name="$PREFIX · "+RULES[1]; description=description(token,RULES[1],p); isActive=false
            sequential {
                starter<_>(structure,Time.ScheduledTimeEvent){parameter(Time.ScheduledTimeEvent.clockTime(p.begins))}
                val t=stateReader<_>(sensor,TemperatureSensorDevice,TemperatureMeasurement)
                val clock=stateReader<_>(structure,Time)
                condition {
                    val day=p.days.map{clock.dayOfWeek equals DayOfWeek.of(it+1)}.reduce{a,b->a or b}
                    expression=(t.measuredValue lessThan p.low.toShort()) and day
                }
                action(plug,OnOffPluginUnitDevice){command(OnOff.on())}
            }
        },
        automation {
            name="$PREFIX · "+RULES[2]; description=description(token,RULES[2],p); isActive=false
            sequential {
                val t=starter<_>(sensor,TemperatureSensorDevice,TemperatureMeasurement)
                condition { expression=t.measuredValue greaterThan p.high.toShort() }
                action(plug,OnOffPluginUnitDevice){command(OnOff.off())}
            }
        },
        automation {
            name="$PREFIX · "+RULES[3]; description=description(token,RULES[3],p); isActive=false
            sequential {
                starter<_>(structure,Time.ScheduledTimeEvent){parameter(Time.ScheduledTimeEvent.clockTime(p.finishes))}
                action(plug,OnOffPluginUnitDevice){command(OnOff.off())}
            }
        },
        automation {
            name="$PREFIX · "+RULES[4]; description=description(token,RULES[4],p); isActive=false
            sequential {
                val t=starter<_>(sensor,TemperatureSensorDevice,TemperatureMeasurement)
                val clock=stateReader<_>(structure,Time)
                condition {
                    val after=clock.currentTime.between(p.finishes,LocalTime.of(23,59,59))
                    val outsideTime=if(p.start==0) after else after or clock.currentTime.between(LocalTime.MIDNIGHT,p.begins.minusSeconds(1))
                    val nonwork=(0..6).filter{it !in p.days}.map{clock.dayOfWeek equals DayOfWeek.of(it+1)}
                    val outside=nonwork.fold(outsideTime){a,b->a or b}
                    expression=(t.measuredValue lessThan p.frostLow) and outside
                }
                action(plug,OnOffPluginUnitDevice){command(OnOff.on())}
            }
        },
        automation {
            name="$PREFIX · "+RULES[5]; description=description(token,RULES[5],p); isActive=false
            sequential {
                val t=starter<_>(sensor,TemperatureSensorDevice,TemperatureMeasurement)
                val clock=stateReader<_>(structure,Time)
                condition {
                    val after=clock.currentTime.between(p.finishes,LocalTime.of(23,59,59))
                    val outsideTime=if(p.start==0) after else after or clock.currentTime.between(LocalTime.MIDNIGHT,p.begins.minusSeconds(1))
                    val nonwork=(0..6).filter{it !in p.days}.map{clock.dayOfWeek equals DayOfWeek.of(it+1)}
                    val outside=nonwork.fold(outsideTime){a,b->a or b}
                    expression=(t.measuredValue greaterThan p.frostHigh) and outside
                }
                action(plug,OnOffPluginUnitDevice){command(OnOff.off())}
            }
        }
    )
}

class OfficeRoutineActivity: ComponentActivity() {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var work:Job?=null
    private lateinit var status:TextView
    private lateinit var rows:LinearLayout
    private lateinit var buttons:List<Button>
    private lateinit var target:EditText
    private lateinit var minimum:EditText
    private lateinit var start:TimePicker
    private lateinit var end:TimePicker
    private lateinit var days:List<CheckBox>
    private var lampBusy:Job?=null
    private val prefs get()=getSharedPreferences("routine_cloud_v1",MODE_PRIVATE)
    private val token:String get()=prefs.getString("owner",null)?:UUID.randomUUID().toString().also{prefs.edit().putString("owner",it).commit()}
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        val r=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(32,32,32,32);setBackgroundColor(android.graphics.Color.parseColor("#141927"))}
        val scroll=ScrollView(this);scroll.addView(r);setContentView(scroll)
        if(android.os.Build.VERSION.SDK_INT>=30){
            window.setDecorFitsSystemWindows(false)
            scroll.setOnApplyWindowInsetsListener{v,i->val b=i.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout());v.setPadding(b.left,b.top,b.right,b.bottom);android.view.WindowInsets.CONSUMED}
            scroll.requestApplyInsets()
        }
        fun text(value:String,size:Float=15f)=TextView(this).apply{text=value;textSize=size;setTextColor(android.graphics.Color.parseColor(if(size>=24f)"#F5F7FF" else "#BDCBDF"));setPadding(0,10,0,10);r.addView(this)}
        text("✦  Office routine",24f)
        text("Working schedule · build "+BuildConfig.VERSION_NAME)
        text("Your existing Google Home routines remain separate. Apply a work schedule only after pausing the originals. Overnight protection is warning-only.")
        val savedPlan=try{RoutinePlan.parse(prefs.getString("plan",null)?:intent.getStringExtra("plan")?:"{}")}catch(_:Exception){RoutinePlan.default}
        val plan=if(savedPlan.start==510 && !prefs.getBoolean("start0815Reviewed",false)) savedPlan.copy(start=495) else savedPlan
        text("Proposed settings · changes take effect only when applied")
        text("Target temperature (°C)")
        target=EditText(this).apply{inputType=android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL;setSingleLine(true);setText(String.format(Locale.US,"%.1f",plan.target))};r.addView(target)
        text("Minimum temperature warning (°C) · no overnight switching")
        minimum=EditText(this).apply{inputType=android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL;setSingleLine(true);setText(String.format(Locale.US,"%.1f",plan.minimum))};r.addView(minimum)
        text("Working days")
        val dayRows=listOf(LinearLayout(this),LinearLayout(this));dayRows.forEach{it.orientation=LinearLayout.HORIZONTAL;r.addView(it)}
        days=listOf("Mon","Tue","Wed","Thu","Fri","Sat","Sun").mapIndexed{i,n->CheckBox(this).apply{text=n;isChecked=i in plan.days;setTextColor(android.graphics.Color.parseColor("#BDCBDF"));dayRows[if(i<4)0 else 1].addView(this)}}
        fun compactTime(label:String,minutes:Int):TimePicker{
            val picker=TimePicker(this).apply{setIs24HourView(true);hour=minutes/60;minute=minutes%60}
            val b=Button(this)
            fun update(){b.text=String.format(Locale.UK,"%s  %02d:%02d",label,picker.hour,picker.minute)}
            update();b.setOnClickListener{android.app.TimePickerDialog(this,{_,h,m->picker.hour=h;picker.minute=m;update()},picker.hour,picker.minute,true).show()};r.addView(b)
            return picker
        }
        start=compactTime("Start",plan.start)
        end=compactTime("Finish",plan.end)
        status=text("Check cloud status or apply a working schedule.")
        rows=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL};r.addView(rows)
        fun button(label:String,click:()->Unit)=Button(this).apply{text=label;isAllCaps=false;setTextColor(android.graphics.Color.parseColor("#E5EDFF"));backgroundTintList=android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#303D54"));setOnClickListener{click()};r.addView(this)}
        val check=button("Check cloud status"){operation("check")}
        text("08:15 starts with a temperature check, even if the room was already cold.")
        val applyWork=button("Apply working schedule"){
            val p=try{readPlan()}catch(_:Exception){status.text="Check temperatures, working days and start/end times.";return@button}
            AlertDialog.Builder(this).setTitle("Apply working schedule?")
                .setMessage("Pause the four original Office routines in Google Home first, and switch the plug off. Verify switching with a supervised lamp before connecting a heater. Only use a heater and plug explicitly approved for this type of scheduled external switching, with independent thermostat and overheat protection. Do not schedule unattended operation unless specifically approved for it. This activates four working-hours rules, not cold protection. No immediate ON command is sent. If activation fails, check and switch off the plug manually.")
                .setNegativeButton("Cancel",null).setPositiveButton("Conditions met — apply"){_,_->operation("work",p)}.show()
        }
        val holiday=button("Holiday · disable all Office Climate rules"){operation("disable")}
        val save=button("Save / update disabled drafts"){
            val p=try{readPlan()}catch(_:Exception){status.text="Enter target 16–22°C, minimum 8–16°C at least 1.5°C below target, at least one day, and finish after start.";return@button}
            AlertDialog.Builder(this).setTitle("Save six inactive Google Home test routines?")
                .setMessage("Confirm that the heater is disconnected and only a lamp is attached. The new rules will remain disabled. Existing Google Home routines are untouched. Target "+p.target+"°C; below "+p.low/100.0+"°C; above "+p.high/100.0+"°C. Cold-protection drafts: below "+p.minimum+"°C, above "+(p.minimum+1)+"°C.")
                .setNegativeButton("Cancel",null).setPositiveButton("Lamp connected — save"){_,_->operation("save",p)}.show()
        }
        val pause=button("Disable Office Climate test routines"){operation("disable")}
        val remove=button("Delete Office Climate test routines"){
            AlertDialog.Builder(this).setTitle("Delete our test routines?").setMessage("Only the Office Climate test drafts created by this installation will be deleted. Other routines remain untouched.").setNegativeButton("Cancel",null).setPositiveButton("Delete"){_,_->operation("delete")}.show()
        }
        val lamp=button("Start supervised lamp shutoff test"){
            AlertDialog.Builder(this).setTitle("Supervised lamp test only")
                .setMessage("Physically disconnect the heater. Connect a small lamp, remain with it, temporarily disable your original Google Home routines, and switch the lamp on manually. The app will schedule a separate OFF-only cloud rule about five minutes ahead. It cannot switch the plug on. The six heating drafts stay disabled. After the test, press End lamp test to remove the temporary rule. If the app or network fails, disconnect the lamp or turn the plug off manually.")
                .setNegativeButton("Cancel",null).setPositiveButton("Lamp only — start"){_,_->lampOperation(true)}.show()
        }
        val cleanup=button("End lamp test · remove temporary rule"){lampOperation(false)}
        buttons=listOf(check,applyWork,save,pause,remove,holiday,lamp,cleanup)
        button("Back to dashboard"){finish()}
        if(intent.getBooleanExtra("holiday",false)) operation("disable")
    }
    private fun readPlan()=RoutinePlan(target.text.toString().toDouble(),start.hour*60+start.minute,end.hour*60+end.minute,days.indices.filter{days[it].isChecked},minimum.text.toString().toDouble())
    private fun own(a:Automation,owner:String)=RULES.any{r->a.name=="$PREFIX · $r" && a.description.orEmpty().startsWith("Office Climate disabled lamp-test draft | $owner | $r | ")}
    private fun operation(op:String,plan:RoutinePlan?=null){
        if(work?.isActive==true||lampBusy?.isActive==true)return
        // A cached holiday confirmation must never survive a failed or interrupted cloud check.
        val wasHoliday=prefs.getBoolean("holidayConfirmed",false)
        prefs.edit().putBoolean("holidayConfirmed",false).remove("holidayCheckedAt").putString("cloudMode","unknown").remove("cloudCheckedAt").commit()
        buttons.forEach{it.isEnabled=false};status.text="Checking Google Home…";rows.removeAllViews()
        work=scope.launch{
            var changed=0
            try{
                withTimeout(120000){
                    val gms=packageManager.getPackageInfo("com.google.android.gms",0).versionName.orEmpty().substringBefore(" ").split(".").mapNotNull{it.toIntOrNull()}
                    require(gms.size>=3 && gms[0]*10000+gms[1]*100+gms[2]>=264332 && SdkRuntimeProbe.missing()==null){"SDK compatibility check failed"}
                    val client=OfficeHomeClient.get(this@OfficeRoutineActivity)
                    val permission=withTimeout(15000){client.hasPermissions().first{it!=PermissionsState.PERMISSIONS_STATE_UNINITIALIZED}}
                    require(permission==PermissionsState.GRANTED){"Authorize Google Home in Settings first"}
                    val structure=client.structures().list().singleOrNull()?:error("Exactly one authorized home is required for this test")
                    val owner=token
                    var existing=structure.automations().first().filter{own(it,owner)}
                    val expectedIds=existing.map{it.id}.toSet()
                    if(op=="disable" || op=="work") removeLampRules(structure,owner)
                    when(op){
                        "save","work"->{
                            require(plan!=null)
                            // Refuse cross-home or ambiguous matching; no other device is ever selected.
                            val devices=structure.devices().list()
                            val sensor=devices.filter{it.name=="TH06"&&it.has(TemperatureSensorDevice)}.singleOrNull()?:error("Unique TH06 sensor not found")
                            val plug=devices.filter{it.name=="Office Heater"&&it.has(OnOffPluginUnitDevice)}.singleOrNull()?:error("Unique Office Heater plug not found")
                            require(existing.none{it.isActive}){"Pause existing Office Climate rules before editing; switch the plug off manually"}
                            if(op=="work"){
                                val visibleLegacy=structure.automations().first().filter{!own(it,owner)&&!isLampRule(it,owner)&&it.isActive&&it.name.startsWith("Office",ignoreCase=true)}
                                require(visibleLegacy.isEmpty()){"Pause the original Office automations in Google Home first"}
                                val on=withTimeout(10000){plug.type(OnOffPluginUnitDevice).first().standardTraits.onOff?.onOff}
                                require(on==false){"Switch the plug off manually before applying the schedule"}
                            }
                            val next=drafts(structure,sensor,plug,plan,owner)
                            for(draft in next){
                                status.text="Saving inactive rule "+(changed+1)+" / 6…"
                                val old=existing.filter{it.name==draft.name}
                                require(old.size<=1){"Duplicate Office Climate test rules; delete drafts first"}
                                if(old.isEmpty()){
                                    val saved=structure.createAutomation(draft)
                                    if(saved.isActive){saved.update{isActive=false};error("Unexpected active cloud response; stopped saving")}
                                }else{
                                    old.single().update{isActive=false;description=draft.description;automationGraph=draft.automationGraph}
                                }
                                changed++
                            }
                            prefs.edit().putString("plan",plan.json()).putBoolean("start0815Reviewed",true).apply()
                            ClimateProtection.setMinimum(this@OfficeRoutineActivity,plan.minimum)
                            if(op=="work"){
                                // Confirm the new plan and all four intended active graphs before enabling anything.
                                val prepared=withTimeout(35000){structure.automations().first{all->
                                    val ours=all.filter{own(it,owner)}
                                    ours.size==RULES.size && ours.map{it.name}.toSet().size==RULES.size && ours.none{it.isActive} &&
                                    ours.all{a->RULES.any{r->a.name=="$PREFIX · $r"&&a.description==description(owner,r,plan)}} &&
                                    ours.filter{it.name in WORK_RULES}.size==4 && ours.filter{it.name in WORK_RULES}.all{it.isValid}
                                }.filter{own(it,owner)}}
                                status.text="Validated. Enabling shutoffs first…"
                                activateWork(structure,owner,prepared)
                            }
                        }
                        "disable"->{
                            if(expectedIds.isEmpty()){status.text="No Office Climate rules found. Holiday not confirmed. Check your original Google Home routines and plug separately.";return@withTimeout}
                            // Disable ON starters before disabling shutoff rules.
                            for(a in existing.filter{it.name in ON_RULES}){a.update{isActive=false};changed++}
                            withTimeout(20000){structure.automations().first{all->all.filter{own(it,owner)&&it.name in ON_RULES}.none{it.isActive}}}
                            for(a in existing.filter{it.name !in ON_RULES}){a.update{isActive=false};changed++}
                        }
                        "delete"->for(a in existing){require(!a.isActive){"Disable the test rules before deleting"};structure.deleteAutomation(a.id);changed++}
                    }
                    existing=withTimeout(20000){
                        structure.automations().first{all->
                            val ours=all.filter{own(it,owner)}
                            when(op){
                                "disable"->expectedIds.isNotEmpty() && ours.map{it.id}.toSet()==expectedIds && ours.none{it.isActive}
                                "delete"->ours.isEmpty()
                                "work"->ours.size==RULES.size && ours.map{it.name}.toSet().size==RULES.size && ours.all{a->a.isActive==(a.name in WORK_RULES) && (!a.isActive || a.isValid) && plan!=null && RULES.any{r->a.name=="$PREFIX · $r"&&a.description==description(owner,r,plan)}}
                                "save"->ours.size==RULES.size && ours.map{it.name}.toSet().size==RULES.size && ours.none{it.isActive} && plan!=null && ours.all{a->RULES.any{r->a.name=="$PREFIX · $r" && a.description==description(owner,r,plan)}}
                                else->true
                            }
                        }.filter{own(it,owner)}
                    }
                    val mode=when{
                        existing.size==RULES.size && existing.map{it.name}.toSet().size==RULES.size && existing.all{it.isActive==(it.name in WORK_RULES) && (!it.isActive||it.isValid)} -> "work"
                        existing.isNotEmpty()&&existing.none{it.isActive}->if(op=="disable"||wasHoliday)"holiday" else "disabled"
                        else->"unknown"
                    }
                    prefs.edit().putString("cloudMode",mode).putLong("cloudCheckedAt",System.currentTimeMillis()).apply()
                    val report=mutableListOf<String>()
                    for(a in existing.sortedBy{it.name}){
                        val issues=if(a.isValid)"" else "\n"+a.validationIssues.joinToString("\n"){ issue ->
                            if(issue is InvalidArgumentsForOperator) {
                                "Operator: "+issue.operator+"\nActual: "+issue.actual.joinToString(", ")+"\nAllowed: "+issue.candidates.joinToString("; "){it.joinToString(", ")}
                            } else issue.javaClass.simpleName
                        }
                        val line=a.name+"\n"+(if(a.isActive)"ACTIVE" else "Disabled")+" · "+(if(a.isValid)"Google validated" else "Invalid")+issues
                        report.add(line)
                        rows.addView(TextView(this@OfficeRoutineActivity).apply{text=line;textSize=16f;setPadding(0,12,0,12)})
                    }
                    if(report.isNotEmpty()) rows.addView(Button(this@OfficeRoutineActivity).apply {
                        text="Copy validation report"
                        setOnClickListener {
                            val cb=getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            cb.setPrimaryClip(android.content.ClipData.newPlainText("Office Climate validation", "Build "+BuildConfig.VERSION_NAME+"\n"+report.joinToString("\n\n")))
                            Toast.makeText(this@OfficeRoutineActivity,"Validation report copied",Toast.LENGTH_SHORT).show()
                        }
                    })
                    if(op=="disable"){
                        val verified=existing.isNotEmpty() && existing.map{it.id}.toSet()==expectedIds && existing.none{it.isActive}
                        prefs.edit().putBoolean("holidayConfirmed",verified).putLong("holidayCheckedAt",if(verified)System.currentTimeMillis() else 0L).apply()
                        status.text=if(verified)"Holiday: all "+existing.size+" Office Climate rules confirmed disabled. Existing Google Home routines are NOT disabled; turn those off separately. Monitoring continues." else "Holiday incomplete: one or more Office Climate rules still active."
                        return@withTimeout
                    }
                    if(op=="check" && wasHoliday && existing.isNotEmpty() && existing.none{it.isActive}){
                        prefs.edit().putBoolean("holidayConfirmed",true).putLong("holidayCheckedAt",System.currentTimeMillis()).apply()
                    }
                    status.text=when{
                        existing.isEmpty()->"No Office Climate test rules found. Other routines are not shown."
                        mode=="work"->"Working schedule confirmed active · four rules. Cold protection is warning-only. Existing routines are separate. No immediate ON command was sent."
                        existing.any{it.isActive}->"Unexpected active rule set. Pause app routines and check the plug manually."
                        existing.size==6 && existing.all{it.isValid}->"Six disabled rules validated by Google. No switching has been tested."
                        else->"Google validated "+existing.count{it.isValid && !it.isActive}+" / 6 disabled rules; "+existing.size+" drafts found. Review issues; do not enable."
                    }
                }
            }catch(e:TimeoutCancellationException){status.text="Cloud readback not confirmed after $changed completed changes. Check cloud status and switch the plug off manually before retrying. No holiday confirmation recorded."}
             catch(e:CancellationException){throw e}
             catch(e:Exception){status.text="Cloud operation stopped after $changed changes: "+(HomeDiagnostics.sanitise(e.message)?:e.javaClass.simpleName)+". Check cloud status and switch the plug off manually before retrying."}
             catch(e:LinkageError){status.text="SDK compatibility error: "+e.javaClass.simpleName}
            finally{buttons.forEach{it.isEnabled=true}}
        }
    }
    // Only the four named work rules can become active here. Shutoff rules first;
    // on failure disable any owned ON rules again, leaving shutoffs available.
    private suspend fun activateWork(structure:Structure,owner:String,prepared:List<Automation>){
        val off=prepared.filter{it.name in WORK_RULES && it.name !in ON_RULES}
        val on=prepared.filter{it.name in WORK_RULES && it.name in ON_RULES}
        require(off.size==2 && on.size==2 && prepared.none{it.isActive} && (off+on).all{it.isValid})
        try{
            for(a in off){a.update{isActive=true}}
            withTimeout(20000){structure.automations().first{all->off.all{wanted->all.any{it.id==wanted.id&&it.isActive&&it.isValid}}}}
            for(a in on){a.update{isActive=true}}
            withTimeout(20000){structure.automations().first{all->val ours=all.filter{own(it,owner)};ours.size==RULES.size&&ours.all{it.isActive==(it.name in WORK_RULES)&&(!it.isActive||it.isValid)}}}
        }catch(e:Throwable){
            // Best effort, not a safety interlock; always report unconfirmed if this fails.
            withContext(NonCancellable){
                runCatching{withTimeout(20000){
                    val all=structure.automations().first().filter{own(it,owner)&&it.name in ON_RULES}
                    for(a in all){a.update{isActive=false}}
                }}
            }
            throw e
        }
    }
    private fun isLampRule(a:Automation,owner:String)=a.name==LAMP_TEST && a.description.orEmpty().startsWith(lampMarker(owner))
    private suspend fun removeLampRules(structure:Structure,owner:String){
        val found=structure.automations().first().filter{isLampRule(it,owner)}
        for(a in found){
            a.update{isActive=false}
            structure.deleteAutomation(a.id)
        }
        withTimeout(20000){structure.automations().first{all->all.none{isLampRule(it,owner)}}}
    }
    // Separate explicit test pathway. Only a scheduled OFF action; never energizes a device.
    private fun lampOperation(startTest:Boolean){
        if(work?.isActive==true||lampBusy?.isActive==true)return
        buttons.forEach{it.isEnabled=false};rows.removeAllViews()
        prefs.edit().putBoolean("holidayConfirmed",false).remove("holidayCheckedAt").putString("cloudMode","unknown").remove("cloudCheckedAt").commit()
        status.text=if(startTest)"Checking disabled heating drafts and lamp state…" else "Removing temporary lamp rule…"
        lampBusy=scope.launch{
            try{
                withTimeout(90000){
                    val gms=packageManager.getPackageInfo("com.google.android.gms",0).versionName.orEmpty().substringBefore(" ").split(".").mapNotNull{it.toIntOrNull()}
                    require(gms.size>=3&&gms[0]*10000+gms[1]*100+gms[2]>=264332&&SdkRuntimeProbe.missing()==null){"SDK compatibility check failed"}
                    val client=OfficeHomeClient.get(this@OfficeRoutineActivity)
                    val permission=withTimeout(15000){client.hasPermissions().first{it!=PermissionsState.PERMISSIONS_STATE_UNINITIALIZED}}
                    require(permission==PermissionsState.GRANTED){"Authorize Google Home in Settings first"}
                    val structure=client.structures().list().singleOrNull()?:error("Exactly one authorized home is required")
                    val owner=token
                    removeLampRules(structure,owner)
                    if(!startTest){status.text="Temporary lamp rule removed. Six heating drafts unchanged.";return@withTimeout}
                    val existing=structure.automations().first().filter{own(it,owner)}
                    require(existing.size==RULES.size&&existing.map{it.name}.toSet().size==RULES.size&&existing.all{it.isValid&&!it.isActive}){"All six heating drafts must be valid and disabled"}
                    val plug=structure.devices().list().filter{it.name=="Office Heater"&&it.has(OnOffPluginUnitDevice)}.singleOrNull()?:error("Unique Office Heater plug not found")
                    val on=withTimeout(10000){plug.type(OnOffPluginUnitDevice).first().standardTraits.onOff?.onOff}
                    require(on==true){"Switch the physically connected test lamp on manually, then retry"}
                    val fire=LocalTime.now().plusMinutes(5).withSecond(0).withNano(0)
                    val nonce=UUID.randomUUID().toString()
                    val marker=lampMarker(owner)+nonce+" | "+fire.toString()
                    val draft=automation {
                        name=LAMP_TEST;description=marker;isActive=false
                        sequential{
                            starter<_>(structure,Time.ScheduledTimeEvent){parameter(Time.ScheduledTimeEvent.clockTime(fire))}
                            action(plug,OnOffPluginUnitDevice){command(OnOff.off())}
                        }
                    }
                    val created=structure.createAutomation(draft)
                    require(!created.isActive){"Unexpected active response. End lamp test immediately."}
                    val validated=withTimeout(20000){structure.automations().first{all->all.any{it.id==created.id&&it.description==marker&&it.isValid&&!it.isActive}}.single{it.id==created.id}}
                    // Only this exact new, validated OFF-only test may become active.
                    val lampEnabled=true
                    validated.update{isActive=lampEnabled}
                    withTimeout(20000){structure.automations().first{all->all.any{it.id==created.id&&it.description==marker&&it.isValid&&it.isActive}}}
                    status.text="OFF-only lamp test scheduled for "+fire.toString()+" (home local time). Stay with the lamp and observe whether it turns off. Then press End lamp test to remove the daily test rule. It does not expire automatically. The six heating drafts remain disabled."
                }
            }catch(e:TimeoutCancellationException){
                status.text="Lamp test confirmation timed out. Press End lamp test to remove any temporary rule; check the plug manually."
            }catch(e:CancellationException){throw e}
             catch(e:Exception){status.text="Lamp test not confirmed: "+(HomeDiagnostics.sanitise(e.message)?:e.javaClass.simpleName)+". Press End lamp test to clean up and check the plug manually."}
             catch(e:LinkageError){status.text="SDK compatibility error. Check the plug manually and remove any temporary lamp rule."}
            finally{buttons.forEach{it.isEnabled=true}}
        }
    }
    override fun onDestroy(){scope.cancel();super.onDestroy()}
}

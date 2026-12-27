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
 * Never send an immediate ON command. Holiday sends OFF, then pauses the rules.
 * External safety controls are required.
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
// Google Home runs clock rules in the home's time zone, not the phone's.
private val HOME_ZONE=java.time.ZoneId.of("Europe/London")
internal const val RESUME_TEXT="The app will make sure the plug is off, then switch its saved schedule back on in Google Home. The heater can then start by itself during working hours. Routines you made in the Google Home app must stay paused. Only use equipment approved for scheduled external switching."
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
    private lateinit var inputs:List<View>
    private lateinit var temperatureValue:TextView
    private lateinit var minimumValue:TextView
    private lateinit var startButton:Button
    private lateinit var endButton:Button
    private var checkedMode="unknown"
    private lateinit var holidayButton:Button
    private lateinit var resumeButton:Button
    private var firstCheck=true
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
        val bg=0xff141927.toInt();val panel=0xff263345.toInt();val ink=0xfff4f7ff.toInt();val muted=0xffbdcbdf.toInt();val accent=0xffa7dce8.toInt()
        fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
        fun rounded(color:Int,radius:Int=20,stroke:Int=0)=android.graphics.drawable.GradientDrawable().apply{
            setColor(color);cornerRadius=dp(radius).toFloat();if(stroke!=0)setStroke(dp(1),stroke)
        }
        val r=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(14),dp(20),dp(24));setBackgroundColor(bg)}
        val scroll=ScrollView(this).apply{isFillViewport=true};scroll.addView(r);setContentView(scroll)
        if(android.os.Build.VERSION.SDK_INT>=30){
            window.setDecorFitsSystemWindows(false)
            scroll.setOnApplyWindowInsetsListener{v,i->val b=i.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout());v.setPadding(b.left,b.top,b.right,b.bottom);android.view.WindowInsets.CONSUMED}
            scroll.requestApplyInsets()
        }
        fun text(value:String,size:Float=14f,host:LinearLayout=r,color:Int=muted)=TextView(this).apply{
            text=value;textSize=size;setTextColor(color);setPadding(0,dp(4),0,dp(4));host.addView(this)
        }
        fun card()=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL;background=rounded(panel,20,0xff41526b.toInt());setPadding(dp(16),dp(14),dp(16),dp(14))
            r.addView(this,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(12)})
        }
        var host=r
        fun button(label:String,click:()->Unit)=Button(this).apply{
            text=label;isAllCaps=false;textSize=15f;setTextColor(ink);background=rounded(0xff35475d.toInt(),14)
            minHeight=dp(48);setPadding(dp(12),dp(10),dp(12),dp(10));setOnClickListener{click()}
            host.addView(this,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(8)})
        }
        val controls=mutableListOf<View>()
        text("✦  OFFICE",12f,color=0xffedce91.toInt())
        text("Your routine",28f,color=ink)
        status=text("Checking your schedule…",14f)
        val savedPlan=try{RoutinePlan.parse(prefs.getString("plan",null)?:intent.getStringExtra("plan")?:"{}")}catch(_:Exception){RoutinePlan.default}
        val plan=if(savedPlan.start==510 && !prefs.getBoolean("start0815Reviewed",false)) savedPlan.copy(start=495) else savedPlan
        val tempCard=card()
        text("Comfort temperature",16f,tempCard,ink)
        fun stepper(title:String,initial:Double,low:Double,high:Double,parent:LinearLayout):Pair<EditText,TextView>{
            val hidden=EditText(this).apply{setText(String.format(Locale.US,"%.1f",initial))}
            val line=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=android.view.Gravity.CENTER_VERTICAL;parent.addView(this)}
            val value=TextView(this).apply{
                text=String.format(Locale.UK,"%.1f°C",initial);textSize=32f;gravity=android.view.Gravity.CENTER;setTextColor(ink)
            }
            fun step(delta:Double,label:String)=Button(this).apply{
                text=label;textSize=24f;setTextColor(accent);contentDescription=if(delta<0)"Decrease "+title else "Increase "+title
                background=rounded(0xff394c63.toInt(),16)
                setOnClickListener{val n=(hidden.text.toString().toDouble()+delta).coerceIn(low,high);hidden.setText(String.format(Locale.US,"%.1f",n));value.text=String.format(Locale.UK,"%.1f°C",n)}
                controls.add(this)
            }
            line.addView(step(-.5,"−"),LinearLayout.LayoutParams(dp(56),dp(56)))
            line.addView(value,LinearLayout.LayoutParams(0,dp(64),1f))
            line.addView(step(.5,"+"),LinearLayout.LayoutParams(dp(56),dp(56)))
            return hidden to value
        }
        val comfort=stepper("comfort temperature",plan.target,16.0,22.0,tempCard);target=comfort.first;temperatureValue=comfort.second
        text("Temperature to maintain during working hours.",13f,tempCard)
        val schedule=card()
        text("Working days",16f,schedule,ink)
        val dayRows=listOf(LinearLayout(this),LinearLayout(this));dayRows.forEach{it.orientation=LinearLayout.HORIZONTAL;schedule.addView(it)}
        days=listOf("Mon","Tue","Wed","Thu","Fri","Sat","Sun").mapIndexed{i,n->
            CheckBox(this).apply{
                text=n;isChecked=i in plan.days;textSize=13f;gravity=android.view.Gravity.CENTER;setTextColor(ink)
                buttonDrawable=null;minHeight=dp(48);contentDescription=n
                fun paint(){background=rounded(if(isChecked)accent else 0xff35475d.toInt(),12);setTextColor(if(isChecked)bg else ink)}
                paint();setOnCheckedChangeListener{_,_->paint()}
                dayRows[if(i<4)0 else 1].addView(this,LinearLayout.LayoutParams(0,dp(48),1f).apply{setMargins(dp(3),dp(4),dp(3),dp(4))})
                controls.add(this)
            }
        }
        fun compactTime(label:String,minutes:Int):Pair<TimePicker,Button>{
            val picker=TimePicker(this).apply{setIs24HourView(true);hour=minutes/60;minute=minutes%60}
            val b=Button(this).apply{isAllCaps=false;textSize=17f;setTextColor(ink);background=rounded(0xff35475d.toInt(),14);minHeight=dp(48)}
            fun update(){b.text=String.format(Locale.UK,"%s  %02d:%02d",label,picker.hour,picker.minute)}
            update();b.setOnClickListener{android.app.TimePickerDialog(this,{_,h,m->picker.hour=h;picker.minute=m;update()},picker.hour,picker.minute,true).show()};controls.add(b)
            return picker to b
        }
        val times=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;schedule.addView(this)}
        val st=compactTime("Start",plan.start);start=st.first;startButton=st.second
        val en=compactTime("Finish",plan.end);end=en.first;endButton=en.second
        for(v in listOf(startButton,endButton))times.addView(v,LinearLayout.LayoutParams(0,dp(52),1f).apply{setMargins(dp(3),dp(8),dp(3),0)})
        text("Checks the room at your start time, even if already cold.",13f,schedule)
        val protection=card()
        text("Cold warning",16f,protection,ink)
        val frost=stepper("cold warning",plan.minimum,8.0,16.0,protection);minimum=frost.first;minimumValue=frost.second
        text("Temperature alerts only. No automatic overnight heating.",13f,protection)
        resumeButton=button("End holiday · resume heating"){confirmResume()}.apply{background=rounded(accent,16);setTextColor(bg);textSize=17f;visibility=View.GONE}
        val applyWork=button("Save schedule"){
            val p=try{readPlan()}catch(_:Exception){status.text="Choose at least one day, a finish after start and a cold warning at least 1.5°C below comfort.";return@button}
            if(checkedMode=="unknown"){status.text="Check schedule status before saving.";return@button}
            val editing=checkedMode=="work"
            AlertDialog.Builder(this).setTitle(if(editing)"Update schedule?" else if(checkedMode=="holiday")"Save and end holiday?" else "Set up app-controlled heating?")
                .setMessage(if(editing)"Switch the plug off manually before saving. The app will pause its own heating rules, update them and verify the new schedule. Original Google Home routines must stay paused. This won't switch the heater on immediately. Use only equipment approved for this operation."
                else "Pause the original Office routines in Google Home and switch the plug off. Verify switching with a supervised lamp before connecting a heater. Only use equipment approved for scheduled external switching, with independent thermostat and overheat protection. Do not schedule unattended operation unless specifically approved. Overnight heating stays disabled.")
                .setNegativeButton("Cancel",null).setPositiveButton("Conditions met — save"){_,_->operation("work",p)}.show()
        }.apply{background=rounded(accent,16);setTextColor(bg);textSize=17f}
        val holiday=button("Holiday · pause heating"){
            AlertDialog.Builder(this).setTitle("Start holiday?").setMessage("This pauses the Office Climate rules in Google Home and switches the Office Heater plug off. Routines you made in the Google Home app are not visible to this app and must be paused there. Temperature warnings continue.").setNegativeButton("Cancel",null).setPositiveButton("Pause"){_,_->operation("disable")}.show()
        }
        holidayButton=holiday
        val check=button("Refresh schedule status"){operation("check")}
        val advanced=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;visibility=View.GONE}
        val advancedToggle=button("Advanced & diagnostics  ▾"){advanced.visibility=if(advanced.visibility==View.GONE)View.VISIBLE else View.GONE}
        r.addView(advanced)
        host=advanced
        text("Development and recovery tools. Not needed for normal schedule changes.",13f,advanced)
        rows=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL};advanced.addView(rows)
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
        buttons=listOf(check,applyWork,save,pause,remove,holiday,resumeButton,lamp,cleanup,advancedToggle)
        inputs=controls
        host=r
        button("Back to dashboard"){if(work?.isActive!=true&&lampBusy?.isActive!=true)finish()}
        onBackPressedDispatcher.addCallback(this,object:androidx.activity.OnBackPressedCallback(true){override fun handleOnBackPressed(){if(work?.isActive==true||lampBusy?.isActive==true)Toast.makeText(this@OfficeRoutineActivity,"Please keep this screen open until the schedule check finishes.",Toast.LENGTH_SHORT).show() else finish()}})
        // Only the original button press may change the cloud. A recreated screen just checks.
        when{
            savedInstanceState==null && intent.getBooleanExtra("holiday",false)->operation("disable")
            savedInstanceState==null && intent.getBooleanExtra("resume",false)->operation("resume")
            else -> operation("check")
        }
    }
    private fun confirmResume(){
        AlertDialog.Builder(this).setTitle("End holiday?").setMessage(RESUME_TEXT)
            .setNegativeButton("Stay on holiday",null).setPositiveButton("Conditions met — resume"){_,_->operation("resume")}.show()
    }
    private fun showHolidayButtons(){
        val away=checkedMode in listOf("holiday","partial") || (checkedMode!="work" && prefs.getBoolean("holidayRequested",false))
        resumeButton.visibility=if(away||checkedMode=="disabled")View.VISIBLE else View.GONE
        holidayButton.visibility=if(checkedMode=="holiday")View.GONE else View.VISIBLE
    }
    private fun showPlan(p:RoutinePlan){
        target.setText(String.format(Locale.US,"%.1f",p.target));temperatureValue.text=String.format(Locale.UK,"%.1f°C",p.target)
        minimum.setText(String.format(Locale.US,"%.1f",p.minimum));minimumValue.text=String.format(Locale.UK,"%.1f°C",p.minimum)
        start.hour=p.start/60;start.minute=p.start%60;end.hour=p.end/60;end.minute=p.end%60
        startButton.text=String.format(Locale.UK,"Start  %02d:%02d",start.hour,start.minute);endButton.text=String.format(Locale.UK,"Finish  %02d:%02d",end.hour,end.minute)
        days.forEachIndexed{i,d->d.isChecked=i in p.days}
    }
    private fun readPlan()=RoutinePlan(target.text.toString().toDouble(),start.hour*60+start.minute,end.hour*60+end.minute,days.indices.filter{days[it].isChecked},minimum.text.toString().toDouble())
    private fun own(a:Automation,owner:String)=RULES.any{r->a.name=="$PREFIX · $r" && a.description.orEmpty().startsWith("Office Climate disabled lamp-test draft | $owner | $r | ")}
    private fun ownerOf(a:Automation)=RuleIdentity.owner(a.name,a.description,PREFIX,RULES)
    private fun marked(a:Automation)=ownerOf(a)!=null
    private fun storedPlan(rules:Collection<Automation>):RoutinePlan? = rules.takeIf{it.size==RULES.size&&it.map{a->a.name}.toSet().size==RULES.size}?.mapNotNull{a->
        try{RoutinePlan.parse(a.description.orEmpty().substringAfter(" | ").substringAfter(" | ").substringAfter(" | ").substringBeforeLast(" | work-v120"))}catch(_:Exception){null}
    }?.takeIf{it.size==RULES.size&&it.distinct().size==1}?.firstOrNull()
    private suspend fun findStructure(client:HomeClient):Structure {
        val homes=client.structures().list()
        return homes.singleOrNull()?:homes.filter{OfficePlug.find(it)!=null}.singleOrNull()?:error("Could not find one home containing the Office Heater plug")
    }
    /** request: check, save, work, resume, disable or delete. Resume is "work" with the stored plan. */
    private fun operation(request:String,edited:RoutinePlan?=null){
        val resume=request=="resume"
        val op=if(resume)"work" else request
        if(work?.isActive==true||lampBusy?.isActive==true)return
        // A cached holiday confirmation must never survive a failed or interrupted cloud check.
        // holidayRequested is your intent. It survives failures until heating is confirmed active again.
        val wasHoliday=prefs.getBoolean("holidayRequested",false)||prefs.getBoolean("holidayConfirmed",false)
        if(wasHoliday)prefs.edit().putBoolean("holidayRequested",true).commit()
        prefs.edit().putBoolean("holidayConfirmed",false).remove("holidayCheckedAt").putString("cloudMode","unknown").remove("cloudCheckedAt").commit()
        checkedMode="unknown"
        (buttons+inputs).forEach{it.isEnabled=false};status.text=if(resume)"Ending holiday…" else if(op=="disable")"Starting holiday…" else if(op=="work")"Saving your schedule…" else "Checking Google Home…";rows.removeAllViews()
        work=scope.launch{
            var changed=0
            try{
                withTimeout(120000){
                    val gms=packageManager.getPackageInfo("com.google.android.gms",0).versionName.orEmpty().substringBefore(" ").split(".").mapNotNull{it.toIntOrNull()}
                    require(gms.size>=3 && gms[0]*10000+gms[1]*100+gms[2]>=264332 && SdkRuntimeProbe.missing()==null){"SDK compatibility check failed"}
                    val client=OfficeHomeClient.get(this@OfficeRoutineActivity)
                    val permission=withTimeout(15000){client.hasPermissions().first{it!=PermissionsState.PERMISSIONS_STATE_UNINITIALIZED}}
                    require(permission==PermissionsState.GRANTED){"Authorize Google Home in Settings first"}
                    val structure=findStructure(client)
                    val everyRule=OfficeRules.load(structure){marked(it)}.filter{marked(it)}
                    // A reinstall or cleared data loses the token, which used to hide live rules from Holiday.
                    RuleIdentity.adopt(prefs.getString("owner",null),everyRule.mapNotNull{ownerOf(it)})?.let{prefs.edit().putString("owner",it).commit()}
                    val owner=token
                    // Holiday covers every rule this app ever made here; editing covers one set only.
                    val mine:(Automation)->Boolean={if(op=="disable")marked(it) else own(it,owner)}
                    var existing=everyRule.filter(mine)
                    val expectedIds=existing.map{it.id}.toSet()
                    val plan=edited?:if(resume)storedPlan(existing)?:prefs.getString("plan",null)?.let{RoutinePlan.parse(it)}?:error("No saved schedule to resume. Press Save schedule instead") else null
                    if(op=="work") removeLampRules(structure,owner)
                    when(op){
                        "save","work"->{
                            require(plan!=null)
                            // Refuse cross-home or ambiguous matching; no other device is ever selected.
                            val devices=structure.devices().list()
                            val sensor=devices.filter{it.name=="TH06"&&it.has(TemperatureSensorDevice)}.singleOrNull()?:error("Unique TH06 sensor not found")
                            val plug=devices.filter{it.name=="Office Heater"&&it.has(OnOffPluginUnitDevice)}.singleOrNull()?:error("Unique Office Heater plug not found")
                            require(existing.map{it.name}.distinct().size==existing.size){"Duplicate app rules found; open Advanced for recovery"}
                            if(op=="save")require(existing.none{it.isActive}){"Pause existing Office Climate rules before editing"}
                            if(op=="work"){
                                require(everyRule.none{!own(it,owner)&&it.isActive}){"Rules from an older install are still active. Press Holiday first, then resume"}
                                val visibleLegacy=structure.automations().first().filter{!own(it,owner)&&!isLampRule(it,owner)&&it.isActive&&it.name.startsWith("Office",ignoreCase=true)}
                                require(visibleLegacy.isEmpty()){"Pause the original Office automations in Google Home first"}
                                if(resume)require(OfficePlug.switchOff(plug)){"The plug could not be confirmed off. Switch it off and try again"}
                                val on=withTimeout(10000){plug.type(OnOffPluginUnitDevice).first().standardTraits.onOff?.onOff}
                                require(on!=null){"Google Home is not reporting the plug state. Check the plug is online"}
                                require(on==false){"Switch the plug off manually before saving the schedule"}
                                if(resume && existing.any{it.isActive}){
                                    // An unfinished holiday leaves a mixed set. The plug is confirmed off, so start clean.
                                    OfficeRules.pause(structure,expectedIds){changed++}
                                    existing=structure.automations().first().filter(mine)
                                    require(existing.map{it.id}.toSet()==expectedIds&&existing.none{it.isActive}){"Previous schedule pause not confirmed"}
                                }
                                if(existing.any{it.isActive}){
                                    require(existing.size==RULES.size && existing.all{it.isActive==(it.name in WORK_RULES)&&(!it.isActive||it.isValid)}){"Schedule state is mixed. Pause app rules and check the plug before retrying."}
                                    status.text="Pausing previous heating rules…"
                                    pauseForUpdate(structure,owner,existing,plug)
                                    existing=structure.automations().first().filter{own(it,owner)}
                                    require(existing.map{it.id}.toSet()==expectedIds&&existing.none{it.isActive}){"Previous schedule pause not confirmed"}
                                    val stillOff=withTimeout(10000){plug.type(OnOffPluginUnitDevice).first().standardTraits.onOff?.onOff}
                                    require(stillOff==false){"Plug switched on during update. Switch it off manually and retry."}
                                }
                            }
                            // Ending a holiday only needs the paused rules switched back on, not rebuilt.
                            val unchanged=resume && existing.size==RULES.size && existing.none{it.isActive} && storedPlan(existing)==plan &&
                                existing.all{a->RULES.any{r->a.description==description(owner,r,plan)}} && existing.filter{it.name in WORK_RULES}.all{it.isValid}
                            val next=if(unchanged)emptyList() else drafts(structure,sensor,plug,plan,owner)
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
                            // Disable ON starters, switch the plug off, and only then disable shutoff rules.
                            // Otherwise a heater already running would lose its automatic switch-off.
                            if(expectedIds.isNotEmpty())prefs.edit().putBoolean("holidayRequested",true).commit()
                            OfficeRules.pause(structure,existing.filter{it.name in ON_RULES}.map{it.id}.toSet()){changed++}
                            status.text="Heating starts paused. Switching the plug off…"
                            val plugOff=OfficePlug.find(structure)?.let{OfficePlug.switchOff(it)}==true
                            val plugText=if(plugOff)"The plug is confirmed off." else "The plug could NOT be confirmed off: switch it off yourself now."
                            if(expectedIds.isEmpty()){
                                status.text="$plugText This app has no rules of its own in Google Home, so there was no schedule to pause. If your heating runs from routines made in the Google Home app, pause them there: Google does not let this app see or change them."
                                return@withTimeout
                            }
                            if(!plugOff){
                                checkedMode="partial"
                                prefs.edit().putString("cloudMode","partial").putLong("cloudCheckedAt",System.currentTimeMillis()).apply()
                                status.text="Holiday incomplete. $plugText Heating starts are paused; the automatic switch-off rules were left on for safety. Press Holiday again to finish."
                                return@withTimeout
                            }
                            OfficeRules.pause(structure,existing.filter{it.name !in ON_RULES}.map{it.id}.toSet()){changed++}
                            removeLampRules(structure,owner)
                        }
                        "delete"->for(a in existing){require(!a.isActive){"Disable the test rules before deleting"};structure.deleteAutomation(a.id);changed++}
                    }
                    existing=withTimeout(20000){
                        structure.automations().first{all->
                            val ours=all.filter(mine)
                            when(op){
                                "disable"->expectedIds.isNotEmpty() && ours.map{it.id}.toSet()==expectedIds && ours.none{it.isActive}
                                "delete"->ours.isEmpty()
                                "work"->ours.size==RULES.size && ours.map{it.name}.toSet().size==RULES.size && ours.all{a->a.isActive==(a.name in WORK_RULES) && (!a.isActive || a.isValid) && plan!=null && RULES.any{r->a.name=="$PREFIX · $r"&&a.description==description(owner,r,plan)}}
                                "save"->ours.size==RULES.size && ours.map{it.name}.toSet().size==RULES.size && ours.none{it.isActive} && plan!=null && ours.all{a->RULES.any{r->a.name=="$PREFIX · $r" && a.description==description(owner,r,plan)}}
                                else->true
                            }
                        }.filter(mine)
                    }
                    val verifiedPlan=storedPlan(existing)
                    val strays=op!="disable" && everyRule.any{!own(it,owner)&&it.isActive}
                    val mode=when{
                        strays->"unknown"
                        verifiedPlan!=null && existing.size==RULES.size && existing.map{it.name}.toSet().size==RULES.size && existing.all{it.isActive==(it.name in WORK_RULES) && (!it.isActive||it.isValid)} -> "work"
                        existing.none{it.isActive}->if(existing.isNotEmpty()&&(op=="disable"||wasHoliday))"holiday" else "disabled"
                        else->"unknown"
                    }
                    checkedMode=mode
                    val edit=prefs.edit().putString("cloudMode",mode).putLong("cloudCheckedAt",System.currentTimeMillis())
                    if(mode=="work"||op=="delete")edit.putBoolean("holidayRequested",false)
                    if((op=="work"||op=="save")&&plan!=null){edit.putString("plan",plan.json()).putBoolean("start0815Reviewed",true);ClimateProtection.setMinimum(this@OfficeRoutineActivity,plan.minimum)}
                    if(mode=="work"&&verifiedPlan!=null){edit.putString("verifiedPlan",verifiedPlan.json()).putString("plan",verifiedPlan.json());if(firstCheck||op=="work")showPlan(verifiedPlan)}else edit.remove("verifiedPlan")
                    firstCheck=false
                    edit.apply()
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
                        status.text=if(verified)"Holiday is on. Plug confirmed off and all "+existing.size+" Office Climate rules paused in Google Home. Routines made in the Google Home app are NOT paused; turn those off there. Monitoring continues." else "Holiday incomplete: one or more Office Climate rules still active."
                        return@withTimeout
                    }
                    if(op=="check" && wasHoliday && existing.isNotEmpty() && existing.none{it.isActive}){
                        prefs.edit().putBoolean("holidayConfirmed",true).putLong("holidayCheckedAt",System.currentTimeMillis()).apply()
                    }
                    status.text=when{
                        strays->"Rules from an older install of this app are still active. Press Holiday to pause them all, then resume."
                        existing.isEmpty()->"Not yet managed by Office Climate. Set up once to save your schedule here."
                        mode=="work"&&resume->"Holiday ended. Your schedule is confirmed active in Google Home. Heating starts at the next temperature reading or start time."
                        mode=="holiday"->"Holiday is on: app rules are paused in Google Home. Press End holiday to resume."
                        mode=="work"->if(op=="work")"Schedule saved and confirmed active. Changes apply to future triggers." else "Schedule active · confirmed with Google Home."
                        existing.any{it.isActive}->"Unexpected active rule set. Pause app routines and check the plug manually."
                        existing.size==6 && existing.all{it.isValid}->"App schedule paused. Original Google Home routines may still be active."
                        else->"Google validated "+existing.count{it.isValid && !it.isActive}+" / 6 disabled rules; "+existing.size+" drafts found. Review issues; do not enable."
                    }
                }
            }catch(e:TimeoutCancellationException){status.text="Cloud readback not confirmed after $changed completed changes. Check cloud status and switch the plug off manually before retrying. "+(if(resume)"Holiday has not been confirmed as ended." else "No holiday confirmation recorded.")}
             catch(e:CancellationException){throw e}
             catch(e:Exception){status.text="Cloud operation stopped after $changed changes: "+(HomeDiagnostics.sanitise(e.message)?:e.javaClass.simpleName)+". Check cloud status and switch the plug off manually before retrying."}
             catch(e:LinkageError){status.text="SDK compatibility error: "+e.javaClass.simpleName}
            finally{(buttons+inputs).forEach{it.isEnabled=true};showHolidayButtons();ClimateWidget.refresh(applicationContext)}
        }
    }
    private suspend fun pauseForUpdate(structure:Structure,owner:String,existing:List<Automation>,plug:HomeDevice){
        val ids=existing.map{it.id}.toSet()
        for(a in existing.filter{it.name in ON_RULES && it.isActive})a.update{isActive=false}
        withTimeout(20000){structure.automations().first{all->
            val ours=all.filter{own(it,owner)};ours.map{it.id}.toSet()==ids&&ours.filter{it.name in ON_RULES}.none{it.isActive}
        }}
        // Keep old shutdown rules available if the plug came on during the pause.
        val offBeforeShutoffPause=withTimeout(10000){plug.type(OnOffPluginUnitDevice).first().standardTraits.onOff?.onOff}
        require(offBeforeShutoffPause==false){"Plug is not confirmed off. Old shutoff rules retained; switch off manually and check status."}
        for(a in existing.filter{it.name !in ON_RULES && it.isActive})a.update{isActive=false}
        withTimeout(20000){structure.automations().first{all->
            val ours=all.filter{own(it,owner)};ours.map{it.id}.toSet()==ids&&ours.none{it.isActive}
        }}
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
        checkedMode="unknown";(buttons+inputs).forEach{it.isEnabled=false};rows.removeAllViews()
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
                    val structure=findStructure(client)
                    val owner=token
                    removeLampRules(structure,owner)
                    if(!startTest){status.text="Temporary lamp rule removed. Six heating drafts unchanged.";return@withTimeout}
                    val existing=structure.automations().first().filter{own(it,owner)}
                    require(existing.size==RULES.size&&existing.map{it.name}.toSet().size==RULES.size&&existing.all{it.isValid&&!it.isActive}){"All six heating drafts must be valid and disabled"}
                    val plug=structure.devices().list().filter{it.name=="Office Heater"&&it.has(OnOffPluginUnitDevice)}.singleOrNull()?:error("Unique Office Heater plug not found")
                    val on=withTimeout(10000){plug.type(OnOffPluginUnitDevice).first().standardTraits.onOff?.onOff}
                    require(on==true){"Switch the physically connected test lamp on manually, then retry"}
                    val fire=LocalTime.now(HOME_ZONE).plusMinutes(5).withSecond(0).withNano(0)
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
            finally{(buttons+inputs).forEach{it.isEnabled=true}}
        }
    }
    override fun onDestroy(){scope.cancel();super.onDestroy()}
}

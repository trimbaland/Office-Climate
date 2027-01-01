'use strict';
const E=Engine,$=id=>document.getElementById(id),key='office-climate-v4';
let stored={};try{stored=JSON.parse(localStorage.getItem(key)||'{}')||{}}catch{}
let c=E.clean(stored.config),test=false,snapshot=null,history=[],used=0,testRate=0;
// Migrate the old default locally only. Never edit a cloud automation on launch.
if(!stored.start0815Reviewed&&c.start===510)c.start=495;
let googleHistory=Observation.clean(stored.googleHistory).map(x=>({...x,source:'google'}));
const checks=['pairPlug','pairSensor','linkTapo','linkTuya','lampCheck','tempCheck','starterCheck'];let googleChecks={};for(const k of checks)googleChecks[k]=stored.googleChecks?.[k]===true;
const routineChecks=['lowRoutine','highRoutine','endRoutine','routineTest'];let observed=Observation.clean(stored.observed),routineFlags={};for(const k of routineChecks)routineFlags[k]=stored.routineFlags?.[k]===true;
const initial=()=>({mode:'off',present:false,heat:false,boostEnd:0,elapsed:0,minute:540,day:0,temp:17.6,online:true,age:0});
let s=initial();
const fmt=n=>String(Math.floor(n/60)).padStart(2,'0')+':'+String(n%60).padStart(2,'0');
const mins=x=>{if(!/^\d\d:\d\d$/.test(x))return NaN;const [h,m]=x.split(':').map(Number);return h*60+m};
function persist(){try{localStorage.setItem(key,JSON.stringify({config:c,googleChecks,observed,routineFlags,googleHistory,start0815Reviewed:true}))}catch{}}
const titles={home:'Office',history:'History',energy:'Energy costs',routine:'Schedule',setup:'Settings'};
function go(tab){$('pageTitle').textContent=titles[tab];$('refreshGoogle').hidden=!['home','history'].includes(tab);for(const p of document.querySelectorAll('.tab'))p.hidden=p.id!==tab;for(const b of document.querySelectorAll('[data-tab]')){const active=b.dataset.tab===tab;b.classList.toggle('selected',active);if(active)b.setAttribute('aria-current','page');else b.removeAttribute('aria-current')} $('content').scrollTop=0;if(tab==='history'&&ready)drawChart();}
let ready=false,outdoor={};
const clock=at=>new Date(at).toLocaleTimeString('en-GB',{hour:'2-digit',minute:'2-digit'});
// Today needs only a time; anything older needs its date.
const when=at=>new Date(at).toDateString()===new Date().toDateString()?clock(at):Observation.date(at);
function disarm(){s.present=false;s.heat=false;s.work=false}
function send(data){try{window.AndroidClimate?.snapshot(JSON.stringify(data))}catch{}}
function render(){
 const cfg={...c,rate:test?testRate:0};const d=E.decide(cfg,s);s={...s,...d};
 const last=observed[observed.length-1],manual=!test&&!snapshot&&!!last,confirmed=routineChecks.every(k=>routineFlags[k]);
 const checked=!!snapshot,isGoogle=checked&&snapshot.source==='google',old=isGoogle&&GoogleSnapshot.stale(snapshot),valid=checked&&snapshot.unit==='°C'&&snapshot.temperature!=null&&snapshot.temperature!==''&&Number.isFinite(Number(snapshot.temperature))&&Number(snapshot.temperature)>=-40&&Number(snapshot.temperature)<=85;
 const plug=checked&&['on','off'].includes(snapshot.plug);
 const hum=checked&&snapshot.humidity!=null&&snapshot.humidity!==''&&Number.isFinite(Number(snapshot.humidity))&&Number(snapshot.humidity)>=0&&Number(snapshot.humidity)<=100;
 const value=test?(d.fault?'—':s.temp.toFixed(1)):valid?Number(snapshot.temperature).toFixed(1):manual?last.temp.toFixed(1):'—';
 const state=test?(d.fault?'Sensor unavailable':c.holiday?'Holiday':d.heat?'Heating':d.allowed?'Holding':s.mode==='off'?'Off':'Standby'):checked?(isGoogle?(old?'Last known reading,':'Checked'):'Home Assistant reading,'):manual?'You entered this':confirmed?'No live reading':'Not connected';
 document.body.classList.toggle('simulating',test);
 const v=value==='—'?NaN:Number(value),goal=d.goal,delta=v-goal;
 $('readingTime').textContent=test?'Simulation':isGoogle&&snapshot.checkedAtMs?when(snapshot.checkedAtMs):manual?when(last.at):checked?snapshot.checkedAt:'';
 $('temperatureDelta').textContent=!Number.isFinite(v)?'Waiting for a reading':(Math.abs(delta)<.05?'At':Math.abs(delta).toFixed(1)+'° '+(delta<0?'below':'above'))+' your '+goal.toFixed(1).replace('.0','')+'° target';
 // One scale for inside, outside and target, so the gap between them is visible.
 const pct=x=>Math.round(Math.max(0,Math.min(100,(x+10)/40*100))*100)/100,out=!test&&Number.isFinite(outdoor.temperature)?outdoor.temperature:NaN,both=Number.isFinite(v)&&Number.isFinite(out);
 const from=both?Math.min(pct(v),pct(out)):0;
 $('scaleFill').style.left=from+'%';$('scaleFill').style.width=Number.isFinite(v)?(both?Math.abs(pct(v)-pct(out)):pct(v))+'%':'0%';$('scaleFill').style.visibility=Number.isFinite(v)?'visible':'hidden';$('scaleFill').classList.toggle('from-out',both&&out<v);
 $('scaleMarker').style.left=pct(goal)+'%';$('scaleRoom').hidden=!Number.isFinite(v);$('scaleRoom').style.left=pct(v)+'%';$('scaleOut').hidden=!Number.isFinite(out);$('scaleOut').style.left=pct(out)+'%';
 $('temperatureScale').setAttribute('aria-label','Scale from minus 10 to 30°C. '+(Number.isFinite(v)?'Inside '+v.toFixed(1)+'°C. ':'No inside reading. ')+(Number.isFinite(out)?'Outside '+out.toFixed(1)+'°C. ':'')+'Target '+goal.toFixed(1)+'°C.');
 $('insideTemp').textContent=Number.isFinite(v)?v.toFixed(1)+'°':'—';$('roomTemp').classList.toggle('unknown',!Number.isFinite(v)||old);paintOutdoor(v);
 $('room').textContent=value;$('roomLabel').textContent=test?'Simulated temperature':checked?'Last room reading':manual?'Last observed temperature':'Room temperature';
 $('status').textContent=state;
 const problem=test?'':isGoogle?(snapshot.error?'Refresh failed. This is from '+when(snapshot.checkedAtMs)+'.':snapshot.sensorOffline?'The sensor offline in Google Home. This is its last known value.':old?'This reading is getting old. Tap refresh.':''):checked||manual?'':'Waiting for your thermometer. Connect Google Home in Settings.';
 $('reason').textContent=problem.replace('The sensor offline','The sensor is offline');$('reason').classList.toggle('fine',!problem);
 $('humidity').textContent=test?'54%':hum?Number(snapshot.humidity).toFixed(0)+'%':manual&&last.hum!==null?last.hum+'%':'—%';
 $('heater').textContent=test?(d.heat?'On':'Off'):plug?(snapshot.plug==='on'?'On':'Off'):manual&&last.plug!=='unknown'?'Was '+last.plug:'Unknown';paintHeater(plug?snapshot.plug:'unknown',old);
 $('heroTarget').textContent=d.goal.toFixed(1)+'°';$('target').textContent=d.goal.toFixed(1)+'°C';$('simTarget').textContent=d.goal.toFixed(1)+'°C';$('homeSchedule').textContent=dayRange(c.days)+', '+fmt(c.start)+' to '+fmt(c.end)+', '+c.target.toFixed(1)+'°C';
 $('band').textContent='Proposed on at '+(d.goal-.5).toFixed(1)+'°C · off at '+(d.goal+.2).toFixed(1)+'°C';
 $('modeInfo').textContent=test?(s.mode==='boost'?d.remaining+' virtual minutes remaining':s.mode==='auto'?'Test routine '+fmt(c.start)+'–'+fmt(c.end):'Test heating off'):'Edit the app-managed schedule in Routine. Original Google Home routines remain separate.';
 $('simModes').hidden=!test;$('simHoliday').hidden=!test;$('externalControls').hidden=test;$('manualCard').hidden=test;$('readingList').hidden=test;$('clearCard').hidden=test||!(observed.length||googleHistory.length);$('routineState').textContent=confirmed?'Lamp tested':'Not verified';$('routineNote').textContent=confirmed?'You confirmed all three lamp-test routines. Current enabled state is unknown.':'Confirm the three lamp-test routines in Settings.';
 $('presence').hidden=!test||s.mode==='off'||c.holiday||d.fault||(s.mode==='auto'&&!d.work);$('presence').textContent=s.present?'Leave office / stop':'Confirm I am in the office';
 for(const m of ['auto','boost','off']){const b=$(m);b.disabled=!test||(m==='boost'&&(c.holiday||d.fault));b.classList.toggle('selected',test&&s.mode===m);b.setAttribute('aria-pressed',test&&s.mode===m);}
 $('minus').disabled=$('plus').disabled=c.eco;
 $('readySummary').textContent='Starts '+fmt(c.start);$('offSummary').textContent='Off at '+fmt(c.end);
 for(const e of document.querySelectorAll('[data-day]')){const on=c.days.includes(Number(e.dataset.day));e.classList.toggle('on',on);if(e.tagName==='BUTTON')e.setAttribute('aria-pressed',on)}
 $('plugStatus').textContent=plug?'Working, '+snapshot.plug:checked?'Unavailable':googleChecks.linkTapo?'Linked (manual)':'Not connected';
 $('sensorStatus').textContent=valid?'Working':checked?'Unavailable':googleChecks.linkTuya?'Linked (manual)':'Not connected';
 $('deviceCount').textContent=(Number(!!plug)+Number(!!valid))+' of 2 devices reporting';
 $('testBanner').hidden=$('testControls').hidden=!test;$('testMode').checked=test;
 $('simtime').value=fmt(s.minute);$('simday').value=s.day;$('simlabel').textContent=s.temp.toFixed(1)+'°C';
 $('learning').textContent=test&&testRate?'Test lead '+E.lead(cfg,s.temp)+' min.':'No verified warm-up samples yet.';
 $('scheduleError').textContent=c.start>=c.end?'End must be after start. Local plan invalid.':'';
 const cost=E.cost(used,c.watts,c.tariff);$('runtime').textContent=test?used+'m':'—';$('simulationEnergy').textContent=test?cost.kwh.toFixed(2)+' kWh':'—';$('cost').textContent=test?'£'+cost.pounds.toFixed(2):'—';
 const combined=[...observed,...googleHistory].sort((a,b)=>a.at-b.at);
 chartData=test?history.map(p=>({temp:p.temp,at:p.elapsed*60000,out:null})):recent(combined);
 $('histText').textContent=test?history.length+' simulated samples':combined.length?chartData.length>1?'Lowest '+Math.min(...chartData.map(p=>p.temp)).toFixed(1)+'°, highest '+Math.max(...chartData.map(p=>p.temp)).toFixed(1)+'°':'Not enough readings to draw yet.':'No readings yet. They appear here once Google Home is connected.';
 $('chart').hidden=chartData.length<2;$('chartKey').hidden=test||chartData.length<2;$('chartOutKey').hidden=!chartData.some(p=>Number.isFinite(p.out));$('clearHistory').hidden=!test;renderObservations();drawChart();
 persist();send({source:test?'test':checked?(isGoogle?'google':'read'):manual?'manual':confirmed?'external':'offline',value:value==='—'?'—':value+'°C',checkedAtMs:isGoogle?snapshot.checkedAtMs:0,status:test?state:checked?(snapshot.error?'Refresh failed':'Checked '+snapshot.checkedAt):manual?Observation.date(last.at):confirmed?'Lamp tests confirmed':'Not connected',target:d.goal.toFixed(1)+'°C',mode:test?s.mode:confirmed?'Google Home':'Not armed',cost:test?'£'+cost.pounds.toFixed(2):'—'});
}
for(const b of document.querySelectorAll('[data-tab]'))b.onclick=()=>go(b.dataset.tab);
for(const b of document.querySelectorAll('[data-go]'))b.onclick=()=>go(b.dataset.go);
for(const [i,name] of ['M','T','W','T','F','S','S'].entries()){let a=document.createElement('span');a.className='day';a.dataset.day=i;a.textContent=name;$('daySummary').append(a);let b=document.createElement('button');b.className='day';b.dataset.day=i;b.textContent=name;b.setAttribute('aria-label',['Monday','Tuesday','Wednesday','Thursday','Friday','Saturday','Sunday'][i]);b.onclick=()=>{c.days=c.days.includes(i)?c.days.filter(x=>x!==i):[...c.days,i];disarm();render()};$('days').append(b)}
for(const m of ['auto','boost','off'])$(m).onclick=()=>{if(!test)return;disarm();s.mode=m;if(m==='boost')s.boostEnd=s.elapsed+60;render()};
$('presence').onclick=()=>{if(!test)return;s.present=!s.present;if(!s.present)s.heat=false;render()};
for(const [id,n] of [['minus',-.5],['plus',.5]])$(id).onclick=()=>{c.target=Math.min(22,Math.max(16,c.target+n));render()};
for(const k of ['eco','holiday','adaptive']){$(k).checked=c[k];$(k).onchange=()=>{c[k]=$(k).checked;if(k==='holiday'){disarm();s.mode='off'}render()}}
for(const k of ['start','end','lead','watts','tariff']){$(k).value=['start','end'].includes(k)?fmt(c[k]):c[k];$(k).onchange=()=>{let v=['start','end'].includes(k)?mins($(k).value):$(k).value===''?NaN:Number($(k).value);if(Number.isFinite(v))c=E.clean({...c,[k]:v});$(k).value=['start','end'].includes(k)?fmt(c[k]):c[k];disarm();render()}}
$('testMode').onchange=()=>{test=$('testMode').checked;s=initial();history=[];used=0;testRate=0;$('simtemp').value=s.temp;$('online').checked=true;$('stale').checked=false;render()};
$('simtemp').oninput=()=>{if(test){s.temp=Number($('simtemp').value);render()}};
$('online').onchange=()=>{if(test){s.online=$('online').checked;disarm();render()}};
$('stale').onchange=()=>{if(test){s.age=$('stale').checked?11:0;disarm();render()}};
$('simday').onchange=()=>{if(test){s.day=Number($('simday').value);disarm();render()}};
$('simtime').onchange=()=>{if(test){let v=mins($('simtime').value);if(Number.isFinite(v))s.minute=v;disarm();render()}};
$('advance').onclick=()=>{if(test){let a=E.advance({...c,rate:testRate},s,15);s=a.state;used+=a.used;history.push(...a.history);history=history.slice(-192);$('stale').checked=s.age>10;render()}};
$('learn').onclick=()=>{if(test){testRate=E.learn(testRate,16,18,30,true);render()}};
$('clearHistory').onclick=()=>{history=[];used=0;render()};
$('connect').onclick=()=>{if(window.AndroidClimate){window.AndroidClimate.connect()}else $('deviceResult').textContent='Connection check is available in Android only.'};
window.onDeviceCheck=r=>{snapshot=r&&r.ok?{...r,checkedAt:new Date().toLocaleTimeString('en-GB',{hour:'2-digit',minute:'2-digit'})}:null;$('deviceResult').textContent=snapshot?'Read-only result · '+snapshot.temperature+' '+snapshot.unit+' · plug '+snapshot.plug+' · last reported '+(snapshot.reported||'unknown'):'Not connected: '+(r?.error||'unknown error');if(snapshot&&test){$('testMode').checked=false;$('testMode').onchange()}else render()};
let chartData=[];
const dayNames=['Mon','Tue','Wed','Thu','Fri','Sat','Sun'];
function dayRange(days){const d=[...days].sort((a,b)=>a-b);if(!d.length)return 'No days';if(d.length>2&&d.at(-1)-d[0]===d.length-1)return dayNames[d[0]]+' to '+dayNames[d.at(-1)];return d.map(x=>dayNames[x]).join(', ')}
function recent(list){if(!list.length)return [];const end=list.at(-1).at;return list.filter(p=>end-p.at<=86400000)}
function drawChart(){
 const cv=$('chart'),list=chartData;if(cv.hidden||list.length<2)return;
 const w=cv.clientWidth||340,h=210,ratio=Math.min(3,globalThis.devicePixelRatio||1);cv.width=Math.round(w*ratio);cv.height=Math.round(h*ratio);
 const g=cv.getContext('2d');g.setTransform(ratio,0,0,ratio,0,0);g.clearRect(0,0,w,h);g.font='12px system-ui,sans-serif';
 const outs=list.map(p=>p.out).filter(Number.isFinite),goal=E.target(c),all=[...list.map(p=>p.temp),...outs,goal];
 let lo=Math.floor(Math.min(...all)-.5),hi=Math.ceil(Math.max(...all)+.5);const step=Math.max(1,Math.ceil((hi-lo)/5));
 const a=list[0].at,b=list.at(-1).at,left=30,right=w-6,top=8,bottom=h-24,x=t=>left+(right-left)*(t-a)/Math.max(1,b-a),y=t=>bottom-(bottom-top)*(t-lo)/(hi-lo);
 g.lineWidth=1;g.fillStyle='#a9b5c7';g.textAlign='right';
 for(let t=lo;t<=hi;t+=step){g.strokeStyle='#2d394d';g.beginPath();g.moveTo(left,y(t));g.lineTo(right,y(t));g.stroke();g.fillText(t+'°',left-7,y(t)+4)}
 if(!test){const n=w<330?3:4;for(let i=0;i<n;i++){const t=a+(b-a)*i/(n-1);g.textAlign=i===0?'left':i===n-1?'right':'center';g.fillText(clock(t),x(t),h-6)}}
 g.strokeStyle='#f2f5fa';g.setLineDash([3,5]);g.beginPath();g.moveTo(left,y(goal));g.lineTo(right,y(goal));g.stroke();g.setLineDash([]);
 // A gap in readings stays a gap: joining it would invent data.
 const line=(key,color)=>{g.strokeStyle=color;g.lineWidth=2.5;g.lineJoin='round';g.beginPath();let before=null;for(const p of list){if(!Number.isFinite(p[key])){before=null;continue}if(before===null||p.at-before>5400000)g.moveTo(x(p.at),y(p[key]));else g.lineTo(x(p.at),y(p[key]));before=p.at}g.stroke()};
 line('out','#8cc4ee');line('temp','#f0b26b');
}
const sky=code=>code===0?'Clear':code===1?'Mostly clear':code===2?'Partly cloudy':code===3?'Cloudy':code===45||code===48?'Foggy':code>=51&&code<=57?'Drizzle':code>=61&&code<=67||code>=80&&code<=82?'Rain':code>=71&&code<=77||code===85||code===86?'Snow':code>=95?'Thunderstorm':'';
function readOutdoor(){try{outdoor=JSON.parse(window.AndroidClimate?.outdoorStatus?.()||'{}')||{}}catch{outdoor={}}}
function paintOutdoor(inside){
 const t=outdoor.temperature,known=!test&&Number.isFinite(t);
 $('outsideTemp').textContent=known?t.toFixed(1)+'°':'—';$('addPlace').hidden=test||!!outdoor.place;
 const parts=[];if(known){const gap=Number.isFinite(inside)?Math.round(inside-t):NaN;if(Number.isFinite(gap)&&gap!==0)parts.push('The room is '+Math.abs(gap)+'° '+(gap>0?'warmer':'colder')+' than outside.');const s=sky(outdoor.code),f=Number.isFinite(outdoor.feels)?'feels like '+Math.round(outdoor.feels).toFixed(0).replace('-0','0')+'°':'';if(s||f)parts.push([s||'Outside',f].filter(Boolean).join(', ')+'.')}else if(outdoor.place)parts.push('Outside temperature is not available right now.');
 $('weatherLine').textContent=parts.join(' ');$('weatherLine').hidden=!parts.length;
 $('placeCurrent').textContent=outdoor.place?'Showing the weather in '+outdoor.place+'.':'Choose the town your office is in.';$('placeClear').hidden=!outdoor.place;
}
window.onOutdoor=x=>{outdoor=x||{};$('placeMessage').textContent=Number.isFinite(outdoor.temperature)?'Saved. It is '+outdoor.temperature.toFixed(1)+'° there now.':'Saved. The temperature will appear after the next refresh.';render()};
window.onPlaces=x=>{
 const host=$('placeResults');host.replaceChildren();const list=Array.isArray(x?.places)?x.places:[];
 $('placeMessage').textContent=x?.error||(list.length?'Tap the right one:':'Nothing found. Try the nearest larger town.');
 for(const p of list){const b=document.createElement('button');b.className='place';b.textContent=p.name;b.onclick=()=>{host.replaceChildren();$('placeSearch').value='';$('placeMessage').textContent='Getting the temperature…';window.AndroidClimate?.setPlace?.(p.name,p.lat,p.lon)};host.append(b)}
};
$('placeFind').onclick=()=>{const q=$('placeSearch').value.trim();if(q.length<2){$('placeMessage').textContent='Type at least two letters.';return}if(!window.AndroidClimate?.searchPlace){$('placeMessage').textContent='Search is available in the Android app.';return}$('placeResults').replaceChildren();$('placeMessage').textContent='Searching…';window.AndroidClimate.searchPlace(q)};
$('placeSearch').onkeydown=e=>{if(e.key==='Enter'){e.preventDefault();$('placeSearch').blur();$('placeFind').onclick()}};
$('placeClear').onclick=()=>{window.AndroidClimate?.clearPlace?.();outdoor={};$('placeMessage').textContent='';render()};
let heatMinutes=60,heaterBusy=false,heaterState={};
const heatLength=m=>m===30?'30 minutes':m===60?'1 hour':'2 hours';
function readHeater(){try{heaterState=JSON.parse(window.AndroidClimate?.heaterStatus?.()||'{}')||{}}catch{heaterState={}}}
function paintHeater(plug,old){
 $('heaterControls').hidden=test;
 if(!test&&plug==='on'&&!old&&heaterState.until>Date.now())$('heater').textContent='On until '+clock(heaterState.until);
 // Off is always offered unless the plug is known to be off: it must never be hard to find.
 const busy=heaterBusy||heaterState.busy===true;
 $('heaterStart').hidden=plug==='on'&&!old;$('heaterOff').hidden=plug==='off'&&!old&&!busy;
 $('heaterOn').disabled=busy;$('heaterOff').disabled=busy;
 $('heaterOn').textContent='Turn on for '+heatLength(heatMinutes);
 for(const b of document.querySelectorAll('[data-heat]'))b.setAttribute('aria-pressed',String(Number(b.dataset.heat)===heatMinutes));
}
function heaterStart(text){heaterBusy=true;$('heaterMessage').textContent=text;render()}
for(const b of document.querySelectorAll('[data-heat]'))b.onclick=()=>{heatMinutes=Number(b.dataset.heat);render()};
$('heaterOn').onclick=()=>{if(!window.AndroidClimate?.heaterOn){$('heaterMessage').textContent='The heater can be switched in the Android app.';return}heaterStart('Setting the switch-off time, then turning on…');window.AndroidClimate.heaterOn(heatMinutes)};
$('heaterOff').onclick=()=>{if(!window.AndroidClimate?.heaterOff){$('heaterMessage').textContent='The heater can be switched in the Android app.';return}heaterStart('Turning off…');window.AndroidClimate.heaterOff()};
window.onHeater=x=>{heaterBusy=false;$('heaterMessage').textContent=x?.cancelled?'':x?.message||'';$('heaterMessage').classList.toggle('danger',x?.ok===false);readGoogle();render()};
function paintGoogle(){let count=checks.filter(k=>googleChecks[k]).length;$('googleProgress').textContent=count+' / 7 manual checks complete. '+(count===7?'Compatibility reported by you.':'Confirm the checks you have performed.');persist();}
for(const k of checks){$(k).checked=googleChecks[k];$(k).onchange=()=>{googleChecks[k]=$(k).checked;paintGoogle()};}
for(const b of document.querySelectorAll('[data-launch]'))b.onclick=()=>{if(window.AndroidClimate?.openSetupApp)window.AndroidClimate.openSetupApp(b.dataset.launch);else $('googleProgress').textContent='Open the corresponding app on Android.';};
function renderObservations(){
 const host=$('observations');host.replaceChildren();host.hidden=test;$('clearObservations').hidden=test||!observed.length;$('clearGoogleHistory').hidden=test||!googleHistory.length;
 if(test)return;
 const row=(cells,head)=>{const el=document.createElement('div');el.className='observation'+(head?' head':'');for(const [text,cls,strong] of cells){const x=document.createElement(strong?'strong':'span');x.textContent=text;if(cls)x.className=cls;el.append(x)}host.append(el)};
 const list=[...observed,...googleHistory].sort((a,b)=>a.at-b.at).slice(-12).reverse();if(!list.length){$('readingList').hidden=true;return}
 row([['Time'],['Inside'],['Humidity'],['Plug']],true);
 for(const p of list)row([[when(p.at)+(p.source==='google'?'':', manual')],[p.temp.toFixed(1)+'°','',true],[p.hum===null?'—':p.hum+'%'],[p.plug==='unknown'?'—':p.plug==='on'?'On':'Off',p.plug]]);
}
$('logReading').onclick=()=>{if(test)return;const p=Observation.make($('manualTemp').value,$('manualHum').value,$('manualPlug').value,Date.now());if(!p){$('logMessage').textContent='Enter a valid temperature and optional humidity.';return;}observed=Observation.clean([...observed,p]);if(snapshot?.source!=='google')snapshot=null;$('manualTemp').value='';$('manualHum').value='';$('manualPlug').value='unknown';$('logMessage').textContent='Observation saved. No device command sent.';render();};
$('clearObservations').onclick=()=>{if(confirm('Delete all manually logged observations?')){observed=[];render();}};
for(const k of routineChecks){$(k).checked=routineFlags[k];$(k).onchange=()=>{routineFlags[k]=$(k).checked;render();};}
$('confirmTests').onclick=()=>{if(!confirm('Confirm both devices are linked and all three routines worked with a lamp, not a heater?'))return;for(const k of checks){googleChecks[k]=true;$(k).checked=true;}for(const k of routineChecks){routineFlags[k]=true;$(k).checked=true;}paintGoogle();$('testConfirmMessage').textContent='Recorded your lamp-test confirmation. No routine has been changed.';render();};
$('signingInfo').onclick=()=>{if(window.AndroidClimate?.signingInfo)window.AndroidClimate.signingInfo();};
let lastVerifiedPlan="",onHoliday=false;
function paintHoliday(p){
 onHoliday=p.cloudMode==='holiday'||(p.cloudMode!=='work'&&p.cloudMode!=='partial'&&p.holidayRequested===true);
 $('holidayRules').textContent=onHoliday?'End holiday and resume heating':'Start holiday';
 $('holidayRules').classList.toggle('primary',onHoliday);
 $('holidayHome').textContent=onHoliday?'End holiday':'Holiday or edit';
}
function paintProtection(){try{const p=JSON.parse(window.AndroidClimate?.protectionStatus?.()||'{}');if(Number.isFinite(p.minimum)&&document.activeElement!==$('minimumProtection'))$('minimumProtection').value=p.minimum;const flags=[];if(p.stale)flags.push('Sensor readings old or unavailable');else {if(p.critical)flags.push('Critical cold');else if(p.cold)flags.push('Below minimum');if(p.humid)flags.push('High humidity');if(p.sensorMissing)flags.push('Temperature or humidity unavailable');}if(!test&&p.cloudMode==='work'&&p.verifiedPlan&&Number.isFinite(p.verifiedPlan.target)&&Number.isFinite(p.verifiedPlan.start)&&Number.isFinite(p.verifiedPlan.end)&&Array.isArray(p.verifiedPlan.days)){const marker=JSON.stringify(p.verifiedPlan);if(marker!==lastVerifiedPlan){lastVerifiedPlan=marker;c=E.clean({...c,...p.verifiedPlan,eco:false});$('start').value=fmt(c.start);$('end').value=fmt(c.end);persist();render();}}else lastVerifiedPlan="";const modeLabel=p.cloudMode==='work'?'Schedule is on':p.cloudMode==='holiday'?'On holiday, heating paused':p.cloudMode==='partial'?'Holiday not finished: switch the plug off':p.cloudMode==='disabled'?'Schedule is paused':'Schedule not checked yet';$('cloudModeStatus').textContent=modeLabel;$('homeCloudMode').textContent=modeLabel;paintHoliday(p);if(p.sensorOffline&&!p.stale)flags.push('Sensor offline in Google Home');if(p.holidayConfirmed&&p.plugOn&&!p.manual)flags.push('The plug is on during your holiday');$('protectionStatus').textContent=flags.join('. ')||'All fine right now.';$('homeProtection').textContent=flags.join('. ');$('dewPoint').textContent=Number.isFinite(p.dew)?p.dew.toFixed(1)+'°C (surfaces colder than this may get damp)':'—';}catch{}}
$('minimumProtection').onchange=()=>{const n=Number($('minimumProtection').value);if(Number.isFinite(n)&&n>=8&&n<=16)window.AndroidClimate?.setProtectionMinimum?.(n);paintProtection()};
$('protectionNotifications').onclick=()=>window.AndroidClimate?.protectionNotifications?.();
function paintWatch(){try{const w=JSON.parse(window.AndroidClimate?.watchStatus?.()||'{}');$('watchUpdates').checked=w.enabled===true;$('watchStatus').textContent=w.permitted===false?'Allow phone notifications first.':w.channelBlocked?'These notifications are blocked in Android settings.':'For your watch, also turn on Office Climate in the Galaxy Wearable app, under Notifications.';}catch{}}
$('watchUpdates').onchange=()=>{if(!test)window.AndroidClimate?.watchUpdates?.($('watchUpdates').checked);paintWatch()};
$('sendWatchReading').onclick=()=>{if(!test)window.AndroidClimate?.sendWatchReading?.()};
$('holidayRules').onclick=()=>{
 if(test){$('routineMessage').textContent='Turn off simulation in Settings first.';return;}
 $('routineMessage').textContent='';
 const action=onHoliday?window.AndroidClimate?.endHoliday:window.AndroidClimate?.holidayRules;
 if(!action){$('routineMessage').textContent='Holiday is available in the Android app.';return;}
 if(onHoliday)window.AndroidClimate.endHoliday();else window.AndroidClimate.holidayRules();
};
$('batterySettings').onclick=()=>window.AndroidClimate?.batterySettings?.();
$('officeRoutines').onclick=()=>{if(test){$('routineMessage').textContent='Exit simulation before opening the cloud editor.';return;}if(window.AndroidClimate?.officeRoutines)window.AndroidClimate.officeRoutines(JSON.stringify({target:c.eco?17.5:c.target,start:c.start,end:c.end,days:c.days,minimum:Number($('minimumProtection').value)||12}));else $('routineMessage').textContent='Cloud editor is available in the Android app.';};
$('nativeHome').onclick=()=>{if(window.AndroidClimate?.nativeHome)window.AndroidClimate.nativeHome()};
let lastGoogleRender='';
function showReason(text){$('reason').textContent=text;$('reason').classList.toggle('fine',!text)}
function mergeNativeHistory(){try{const raw=JSON.parse(window.AndroidClimate?.googleHistory?.()||'[]');const combined=Observation.clean([...googleHistory,...raw]);const unique=new Map();for(const x of combined)unique.set(x.at,{...x,source:'google'});const next=[...unique.values()].slice(-500);const changed=JSON.stringify(next)!==JSON.stringify(googleHistory);googleHistory=next;return changed}catch{return false}}
function paintBackground(){try{const b=JSON.parse(window.AndroidClimate?.backgroundStatus?.()||'{}');$('backgroundEnabled').checked=b.enabled!==false;$('backgroundStatus').textContent=b.enabled===false?'Off. Readings update only while the app is open.':b.scheduleFailed?'Android would not schedule checks. Reopen the app to try again.':!b.scheduled?'Starts once Google Home is connected.':'About every 15 minutes.'+(b.lastSuccess?' Last worked '+when(b.lastSuccess)+'.':'')+(b.lastAttempt>b.lastSuccess+60000&&b.result?' Last try: '+b.result+'.':'');$('batteryStatus').textContent=b.unrestricted?'Battery setting is Unrestricted, which is best for this.':b.restricted?'Android is blocking background refresh. Open battery settings and choose Unrestricted.':'Android may skip checks. For reliable refresh, open battery settings and choose Unrestricted.';$('batterySettings').hidden=b.unrestricted===true;}catch{}}
$('backgroundEnabled').onchange=()=>{window.AndroidClimate?.backgroundEnabled?.($('backgroundEnabled').checked);paintBackground()};
$('clearGoogleHistory').onclick=()=>{if(confirm('Delete saved Google Home temperature history?')){window.AndroidClimate?.clearGoogleHistory?.();googleHistory=[];lastGoogleRender='';render();}};
function readGoogle(){
 if(test)return;
 readOutdoor();readHeater();const historyChanged=mergeNativeHistory();paintBackground();paintProtection();paintWatch();
 let raw=null,next=null;try{raw=JSON.parse(window.AndroidClimate?.googleSnapshot()||'{}');next=GoogleSnapshot.parse(raw)}catch{}
 if(next){
  const marker=JSON.stringify([next,GoogleSnapshot.stale(next),raw.attemptAtMs,outdoor.temperature,outdoor.place,heaterState.until,heaterState.busy]);
  if(historyChanged||marker!==lastGoogleRender||snapshot?.source!=='google'){lastGoogleRender=marker;snapshot=next;googleHistory=GoogleSnapshot.append(googleHistory,next);render();}
 }else {if(historyChanged)render();if(raw?.error&&!snapshot)showReason(raw.error+'. Check Google Home in Settings.');}
}
$('refreshGoogle').onclick=()=>{if(window.AndroidClimate?.refreshGoogle){window.AndroidClimate.refreshGoogle();showReason('Requesting a new reading…');}else showReason('Available in the Android app.');};
readOutdoor();readHeater();paintGoogle();go('home');render();ready=true;readGoogle();
setInterval(()=>{if(!document.hidden&&!test)readGoogle()},5000);
document.addEventListener('visibilitychange',()=>{if(!document.hidden&&!test)readGoogle()});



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
function go(tab){for(const p of document.querySelectorAll('.tab'))p.hidden=p.id!==tab;for(const b of document.querySelectorAll('[data-tab]')){const active=b.dataset.tab===tab;b.classList.toggle('selected',active);if(active)b.setAttribute('aria-current','page');else b.removeAttribute('aria-current')} $('content').scrollTop=0;}
function disarm(){s.present=false;s.heat=false;s.work=false}
function send(data){try{window.AndroidClimate?.snapshot(JSON.stringify(data))}catch{}}
function render(){
 const cfg={...c,rate:test?testRate:0};const d=E.decide(cfg,s);s={...s,...d};
 const last=observed[observed.length-1],manual=!test&&!snapshot&&!!last,confirmed=routineChecks.every(k=>routineFlags[k]);
 const checked=!!snapshot,isGoogle=checked&&snapshot.source==='google',old=isGoogle&&GoogleSnapshot.stale(snapshot),valid=checked&&snapshot.unit==='°C'&&snapshot.temperature!=null&&snapshot.temperature!==''&&Number.isFinite(Number(snapshot.temperature))&&Number(snapshot.temperature)>=-40&&Number(snapshot.temperature)<=85;
 const plug=checked&&['on','off'].includes(snapshot.plug);
 const hum=checked&&snapshot.humidity!=null&&snapshot.humidity!==''&&Number.isFinite(Number(snapshot.humidity))&&Number(snapshot.humidity)>=0&&Number(snapshot.humidity)<=100;
 const value=test?(d.fault?'—':s.temp.toFixed(1)):valid?Number(snapshot.temperature).toFixed(1):manual?last.temp.toFixed(1):'—';
 const state=test?(d.fault?'Sensor unavailable':c.holiday?'Holiday':d.heat?'Heating':d.allowed?'Holding':s.mode==='off'?'Off':'Standby'):checked?(isGoogle?(old?'Cached reading':'Google Home'):'Read-only check'):manual?'Manual reading':confirmed?'Routines tested':'Not connected';
 document.body.classList.toggle('simulating',test);
 const v=value==='—'?NaN:Number(value),goal=d.goal,delta=v-goal;
 $('readingTime').textContent=test?'Simulation':isGoogle&&snapshot.checkedAtMs?new Date(snapshot.checkedAtMs).toLocaleString('en-GB',{day:'numeric',month:'short',hour:'2-digit',minute:'2-digit'}):manual?Observation.date(last.at):checked?snapshot.checkedAt:'Waiting';
 $('temperatureDelta').textContent=!Number.isFinite(v)?'Waiting for a reading':(old||snapshot?.error?'Last reading · ':manual?'Manual · ':'')+(Math.abs(delta)<.05?'At planned target':Math.abs(delta).toFixed(1)+'°C '+(delta<0?'below':'above')+' planned target');
 const pct=x=>Math.round(Math.max(0,Math.min(100,(x-5)/25*100))*100)/100;
 $('scaleFill').style.width=Number.isFinite(v)?pct(v)+'%':'0%';$('scaleFill').style.visibility=Number.isFinite(v)?'visible':'hidden';$('scaleMarker').style.left=pct(goal)+'%';
 $('temperatureScale').setAttribute('aria-label',Number.isFinite(v)?v.toFixed(1)+'°C on a 5 to 30°C scale; planned target '+goal.toFixed(1)+'°C':'No current temperature reading; planned target '+goal.toFixed(1)+'°C');
 $('room').textContent=value;$('roomLabel').textContent=test?'Simulated temperature':checked?'Last room reading':manual?'Last observed temperature':'Room temperature';
 $('status').textContent=state;$('status').className='state'+(test&&d.heat?' warm':checked&&!old?' ok':'');
 $('reason').textContent=test?'Test only · no physical output':checked?(isGoogle?(snapshot.error?'Refresh failed · last checked ':old?'Cached · last checked ':'Google Home · checked ')+snapshot.checkedAt+(snapshot.sensorOffline?' · sensor offline, last known value':''):'Snapshot checked '+snapshot.checkedAt+' · not live'):manual?'Manually logged '+Observation.date(last.at)+' · not live':confirmed?'Google Home routines confirmed by you · no live feed':'Waiting for your thermometer';
 $('humidity').textContent=test?'54%':hum?Number(snapshot.humidity).toFixed(0)+'%':manual&&last.hum!==null?last.hum+'%':'—%';
 $('heater').textContent=test?(d.heat?'On':'Off'):plug?'Plug '+snapshot.plug:manual&&last.plug!=='unknown'?'Was '+last.plug:'Unknown';
 $('heroTarget').textContent=d.goal.toFixed(1)+'°C';$('target').textContent=d.goal.toFixed(1)+'°C';
 $('band').textContent='Proposed on at '+(d.goal-.5).toFixed(1)+'°C · off at '+(d.goal+.2).toFixed(1)+'°C';
 $('modeInfo').textContent=test?(s.mode==='boost'?d.remaining+' virtual minutes remaining':s.mode==='auto'?'Test routine '+fmt(c.start)+'–'+fmt(c.end):'Test heating off'):'Edit the app-managed schedule in Routine. Original Google Home routines remain separate.';
 $('simModes').hidden=!test;$('simHoliday').hidden=!test;$('externalControls').hidden=test;$('manualCard').hidden=test;$('routineState').textContent=confirmed?'Lamp tested':'Not verified';$('routineNote').textContent=confirmed?'You confirmed all three lamp-test routines. Current enabled state is unknown.':'Confirm the three lamp-test routines in Settings.';
 $('presence').hidden=!test||s.mode==='off'||c.holiday||d.fault||(s.mode==='auto'&&!d.work);$('presence').textContent=s.present?'Leave office / stop':'Confirm I am in the office';
 for(const m of ['auto','boost','off']){const b=$(m);b.disabled=!test||(m==='boost'&&(c.holiday||d.fault));b.classList.toggle('selected',test&&s.mode===m);b.setAttribute('aria-pressed',test&&s.mode===m);}
 $('minus').disabled=$('plus').disabled=c.eco;
 $('readySummary').textContent='Start '+fmt(c.start);$('offSummary').textContent='Off at '+fmt(c.end);
 for(const e of document.querySelectorAll('[data-day]')){const on=c.days.includes(Number(e.dataset.day));e.classList.toggle('on',on);if(e.tagName==='BUTTON')e.setAttribute('aria-pressed',on)}
 $('plugStatus').textContent=plug?'Checked · '+snapshot.plug:checked?'Unavailable':googleChecks.linkTapo?'Linked (manual)':'Not connected';
 $('sensorStatus').textContent=valid?'Checked':checked?'Unavailable':googleChecks.linkTuya?'Linked (manual)':'Not connected';
 $('deviceCount').textContent=(Number(!!plug)+Number(!!valid))+' / 2 API checked';
 $('testBanner').hidden=$('testControls').hidden=!test;$('testMode').checked=test;
 $('simtime').value=fmt(s.minute);$('simday').value=s.day;$('simlabel').textContent=s.temp.toFixed(1)+'°C';
 $('learning').textContent=test&&testRate?'Test lead '+E.lead(cfg,s.temp)+' min.':'No verified warm-up samples yet.';
 $('scheduleError').textContent=c.start>=c.end?'End must be after start. Local plan invalid.':'';
 const cost=E.cost(used,c.watts,c.tariff);$('runtime').textContent=test?used+'m':'—';$('simulationEnergy').textContent=test?cost.kwh.toFixed(2)+' kWh':'—';$('cost').textContent=test?'£'+cost.pounds.toFixed(2):'—';
 const combined=[...observed,...googleHistory].sort((a,b)=>a.at-b.at);
 $('histText').textContent=test?history.length+' simulated samples':combined.length?combined.length+' observations · '+googleHistory.length+' Google Home snapshots':'No temperature observations yet.';$('chart').hidden=!test&&combined.length<2;$('clearHistory').hidden=!test;renderObservations();
 if(test||combined.length>=2){const samples=test?history:combined;const lo=Math.floor(Math.min(17,...samples.map(p=>p.temp)))-1,hi=Math.ceil(Math.max(21,...samples.map(p=>p.temp)))+1;let g=$('chart').getContext('2d');g.clearRect(0,0,640,240);g.strokeStyle='#a3ecda';g.lineWidth=4;g.beginPath();samples.forEach((p,i)=>{let x=20+600*i/Math.max(1,samples.length-1),y=220-200*(p.temp-lo)/(hi-lo);if(i)g.lineTo(x,y);else{g.moveTo(x,y);if(samples.length===1)g.lineTo(x+2,y)}});g.stroke()}
 persist();send({source:test?'test':checked?(isGoogle?'google':'read'):manual?'manual':confirmed?'external':'offline',value:value==='—'?'—':value+'°C',checkedAtMs:isGoogle?snapshot.checkedAtMs:0,status:test?state:checked?(snapshot.error?'Refresh failed':'Checked '+snapshot.checkedAt):manual?Observation.date(last.at):confirmed?'Lamp tests confirmed':'Not connected',target:d.goal.toFixed(1)+'°C',mode:test?s.mode:confirmed?'Google Home':'Not armed',cost:test?'£'+cost.pounds.toFixed(2):'—'});
}
for(const b of document.querySelectorAll('[data-tab]'))b.onclick=()=>go(b.dataset.tab);
for(const b of document.querySelectorAll('[data-go]'))b.onclick=()=>go(b.dataset.go);
$('quickSettings').onclick=()=>go('setup');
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
function paintGoogle(){let count=checks.filter(k=>googleChecks[k]).length;$('googleProgress').textContent=count+' / 7 manual checks complete. '+(count===7?'Compatibility reported by you.':'Confirm the checks you have performed.');persist();}
for(const k of checks){$(k).checked=googleChecks[k];$(k).onchange=()=>{googleChecks[k]=$(k).checked;paintGoogle()};}
for(const b of document.querySelectorAll('[data-launch]'))b.onclick=()=>{if(window.AndroidClimate?.openSetupApp)window.AndroidClimate.openSetupApp(b.dataset.launch);else $('googleProgress').textContent='Open the corresponding app on Android.';};
function renderObservations(){
 const host=$('observations');host.replaceChildren();host.hidden=test;$('clearObservations').hidden=test||!observed.length;$('clearGoogleHistory').hidden=test||!googleHistory.length;
 if(test)return;
 for(const p of [...observed,...googleHistory].sort((a,b)=>a.at-b.at).slice(-12).reverse()){const row=document.createElement('div');row.className='row observation';const a=document.createElement('strong');a.textContent=p.temp.toFixed(1)+'°C';const b=document.createElement('span');b.className='small';b.textContent=(p.source==='google'?'Google Home · ':'Manual · ')+Observation.date(p.at)+(p.hum===null?'':' · '+p.hum+'%')+(p.plug==='unknown'?'':' · plug '+p.plug);row.append(a,b);host.append(row);}
}
$('logReading').onclick=()=>{if(test)return;const p=Observation.make($('manualTemp').value,$('manualHum').value,$('manualPlug').value,Date.now());if(!p){$('logMessage').textContent='Enter a valid temperature and optional humidity.';return;}observed=Observation.clean([...observed,p]);if(snapshot?.source!=='google')snapshot=null;$('manualTemp').value='';$('manualHum').value='';$('manualPlug').value='unknown';$('logMessage').textContent='Observation saved. No device command sent.';render();};
$('clearObservations').onclick=()=>{if(confirm('Delete all manually logged observations?')){observed=[];render();}};
for(const k of routineChecks){$(k).checked=routineFlags[k];$(k).onchange=()=>{routineFlags[k]=$(k).checked;render();};}
$('confirmTests').onclick=()=>{if(!confirm('Confirm both devices are linked and all three routines worked with a lamp, not a heater?'))return;for(const k of checks){googleChecks[k]=true;$(k).checked=true;}for(const k of routineChecks){routineFlags[k]=true;$(k).checked=true;}paintGoogle();$('testConfirmMessage').textContent='Recorded your lamp-test confirmation. No routine has been changed.';render();};
$('signingInfo').onclick=()=>{if(window.AndroidClimate?.signingInfo)window.AndroidClimate.signingInfo();};
let lastVerifiedPlan="",onHoliday=false;
function paintHoliday(p){
 onHoliday=p.cloudMode==='holiday'||(p.cloudMode!=='work'&&p.cloudMode!=='partial'&&p.holidayRequested===true);
 $('holidayRules').textContent=onHoliday?'End holiday · resume heating':'Holiday · pause heating';
 $('holidayRules').classList.toggle('primary',onHoliday);
 $('holidayHome').textContent=onHoliday?'On holiday · end it here ›':'Holiday & routine controls ›';
}
function paintProtection(){try{const p=JSON.parse(window.AndroidClimate?.protectionStatus?.()||'{}');if(Number.isFinite(p.minimum)&&document.activeElement!==$('minimumProtection'))$('minimumProtection').value=p.minimum;const flags=[];if(p.stale)flags.push('Sensor readings old or unavailable');else {if(p.critical)flags.push('Critical cold');else if(p.cold)flags.push('Below minimum');if(p.humid)flags.push('High humidity');if(p.sensorMissing)flags.push('Temperature or humidity unavailable');}if(!test&&p.cloudMode==='work'&&p.verifiedPlan&&Number.isFinite(p.verifiedPlan.target)&&Number.isFinite(p.verifiedPlan.start)&&Number.isFinite(p.verifiedPlan.end)&&Array.isArray(p.verifiedPlan.days)){const marker=JSON.stringify(p.verifiedPlan);if(marker!==lastVerifiedPlan){lastVerifiedPlan=marker;c=E.clean({...c,...p.verifiedPlan,eco:false});$('start').value=fmt(c.start);$('end').value=fmt(c.end);persist();render();}}else lastVerifiedPlan="";const modeLabel=p.cloudMode==='work'?'Work schedule · last confirmed active':p.cloudMode==='holiday'?'Holiday · app rules paused':p.cloudMode==='partial'?'Holiday incomplete · switch the plug off':p.cloudMode==='disabled'?'App rules disabled':'App rules not checked';$('cloudModeStatus').textContent=modeLabel+(p.cloudCheckedAt?' · '+Observation.date(p.cloudCheckedAt):'')+' · original routines separate';$('homeCloudMode').textContent=modeLabel+(p.cloudCheckedAt?' · '+Observation.date(p.cloudCheckedAt):'');paintHoliday(p);if(p.sensorOffline&&!p.stale)flags.push('Sensor offline in Google Home');if(p.holidayConfirmed)flags.push('App rules last confirmed disabled '+(p.holidayCheckedAt?Observation.date(p.holidayCheckedAt):'(time unknown)')+'; check original routines and plug');$('protectionStatus').textContent=flags.join(' · ')||'Monitoring';$('homeProtection').textContent=flags.length?flags.join(' · '):'Monitoring · '+(Number.isFinite(p.minimum)?p.minimum+'°C minimum warning':'minimum warning');$('dewPoint').textContent=Number.isFinite(p.dew)?p.dew.toFixed(1)+'°C (condensation possible on colder surfaces)':'—';}catch{}}
$('minimumProtection').onchange=()=>{const n=Number($('minimumProtection').value);if(Number.isFinite(n)&&n>=8&&n<=16)window.AndroidClimate?.setProtectionMinimum?.(n);paintProtection()};
$('protectionNotifications').onclick=()=>window.AndroidClimate?.protectionNotifications?.();
function paintWatch(){try{const w=JSON.parse(window.AndroidClimate?.watchStatus?.()||'{}');$('watchUpdates').checked=w.enabled===true;$('watchStatus').textContent=(w.permitted===false?'Allow phone notifications first. ':w.channelBlocked?'Office climate updates channel blocked. ':w.enabled?'Updates on. ':'Optional updates off. ')+'Enable Office Climate in Galaxy Wearable → Watch settings → Notifications → App notifications.';}catch{}}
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
function mergeNativeHistory(){try{const raw=JSON.parse(window.AndroidClimate?.googleHistory?.()||'[]');const combined=Observation.clean([...googleHistory,...raw]);const unique=new Map();for(const x of combined)unique.set(x.at,{...x,source:'google'});const next=[...unique.values()].slice(-500);const changed=JSON.stringify(next)!==JSON.stringify(googleHistory);googleHistory=next;return changed}catch{return false}}
function paintBackground(){try{const b=JSON.parse(window.AndroidClimate?.backgroundStatus?.()||'{}');$('backgroundEnabled').checked=b.enabled!==false;$('backgroundStatus').textContent=(b.enabled===false?'Paused':b.scheduled?'Scheduled · approximately every 15 min':b.scheduleFailed?'Could not schedule':'Waiting for Google Home access')+(b.lastAttempt?' · Last attempt '+Observation.date(b.lastAttempt):'')+(b.lastSuccess?' · Last success '+Observation.date(b.lastSuccess):'')+(b.result?' · '+b.result:'');$('batteryStatus').textContent=b.unrestricted?'Battery setting: Unrestricted.':b.restricted?'Battery setting: Restricted. Android is blocking background refresh.':'Battery setting: not Unrestricted, so Android may delay or skip checks.';$('batterySettings').hidden=b.unrestricted===true;}catch{}}
$('backgroundEnabled').onchange=()=>{window.AndroidClimate?.backgroundEnabled?.($('backgroundEnabled').checked);paintBackground()};
$('clearGoogleHistory').onclick=()=>{if(confirm('Delete saved Google Home temperature history?')){window.AndroidClimate?.clearGoogleHistory?.();googleHistory=[];lastGoogleRender='';render();}};
function readGoogle(){
 if(test)return;
 const historyChanged=mergeNativeHistory();paintBackground();paintProtection();paintWatch();
 let raw=null,next=null;try{raw=JSON.parse(window.AndroidClimate?.googleSnapshot()||'{}');next=GoogleSnapshot.parse(raw)}catch{}
 if(next){
  const marker=JSON.stringify([next,GoogleSnapshot.stale(next),raw.attemptAtMs]);
  if(historyChanged||marker!==lastGoogleRender||snapshot?.source!=='google'){lastGoogleRender=marker;snapshot=next;googleHistory=GoogleSnapshot.append(googleHistory,next);render();}
 }else {if(historyChanged)render();if(raw?.error&&!snapshot)$('reason').textContent=raw.error+' · check Google Home in Settings';}
}
$('refreshGoogle').onclick=()=>{if(window.AndroidClimate?.refreshGoogle){window.AndroidClimate.refreshGoogle();$('reason').textContent='Requesting Google Home snapshot…';}else $('reason').textContent='Available in the Android app.';};
paintGoogle();go('home');render();readGoogle();
setInterval(()=>{if(!document.hidden&&!test)readGoogle()},5000);
document.addEventListener('visibilitychange',()=>{if(!document.hidden&&!test)readGoogle()});



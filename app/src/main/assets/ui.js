'use strict';
const E=Engine,$=id=>document.getElementById(id),key='office-climate-v4';
let stored={};try{stored=JSON.parse(localStorage.getItem(key)||'{}')||{}}catch{}
let c=E.clean(stored.config),test=false,snapshot=null,history=[],used=0,testRate=0;
const checks=['pairPlug','pairSensor','linkTapo','linkTuya','lampCheck','tempCheck','starterCheck'];let googleChecks={};for(const k of checks)googleChecks[k]=stored.googleChecks?.[k]===true;
const initial=()=>({mode:'off',present:false,heat:false,boostEnd:0,elapsed:0,minute:540,day:0,temp:17.6,online:true,age:0});
let s=initial();
const fmt=n=>String(Math.floor(n/60)).padStart(2,'0')+':'+String(n%60).padStart(2,'0');
const mins=x=>{if(!/^\d\d:\d\d$/.test(x))return NaN;const [h,m]=x.split(':').map(Number);return h*60+m};
function persist(){try{localStorage.setItem(key,JSON.stringify({config:c,googleChecks}))}catch{}}
function go(tab){for(const p of document.querySelectorAll('.tab'))p.hidden=p.id!==tab;for(const b of document.querySelectorAll('[data-tab]')){const active=b.dataset.tab===tab;b.classList.toggle('selected',active);if(active)b.setAttribute('aria-current','page');else b.removeAttribute('aria-current')} $('content').scrollTop=0;}
function disarm(){s.present=false;s.heat=false;s.work=false}
function send(data){try{window.AndroidClimate?.snapshot(JSON.stringify(data))}catch{}}
function render(){
 const cfg={...c,rate:test?testRate:0};const d=E.decide(cfg,s);s={...s,...d};
 const checked=!!snapshot,valid=checked&&snapshot.unit==='°C'&&snapshot.temperature!==''&&Number.isFinite(Number(snapshot.temperature))&&Number(snapshot.temperature)>=-40&&Number(snapshot.temperature)<=85;
 const plug=checked&&['on','off'].includes(snapshot.plug);
 const hum=checked&&snapshot.humidity!=null&&snapshot.humidity!==''&&Number.isFinite(Number(snapshot.humidity))&&Number(snapshot.humidity)>=0&&Number(snapshot.humidity)<=100;
 const value=test?(d.fault?'—':s.temp.toFixed(1)):valid?Number(snapshot.temperature).toFixed(1):'—';
 const state=test?(d.fault?'Sensor unavailable':c.holiday?'Holiday':d.heat?'Heating':d.allowed?'Holding':s.mode==='off'?'Off':'Standby'):checked?'Read-only check':'Not connected';
 $('room').textContent=value;$('roomLabel').textContent=test?'Simulated temperature':checked?'Last room reading':'Room temperature';
 $('status').textContent=state;$('status').className='state'+(test&&d.heat?' warm':checked?' ok':'');
 $('reason').textContent=test?'Test only · no physical output':checked?'Snapshot checked '+snapshot.checkedAt+' · not live':'Waiting for your thermometer';
 $('humidity').textContent=test?'54%':hum?Number(snapshot.humidity).toFixed(0)+'%':'—%';
 $('heater').textContent=test?(d.heat?'On':'Off'):plug?'Plug '+snapshot.plug:'Unknown';
 $('heroTarget').textContent=d.goal.toFixed(1)+'°C';$('target').textContent=d.goal.toFixed(1)+'°C';
 $('band').textContent='Proposed on at '+(d.goal-.5).toFixed(1)+'°C · off at '+(d.goal+.2).toFixed(1)+'°C';
 $('modeInfo').textContent=test?(s.mode==='boost'?d.remaining+' virtual minutes remaining':s.mode==='auto'?'Test routine '+fmt(c.start)+'–'+fmt(c.end):'Test heating off'):'Set up devices in Google Home first. Heating is not enabled.';
 $('presence').hidden=!test||s.mode==='off'||c.holiday||d.fault||(s.mode==='auto'&&!d.work);$('presence').textContent=s.present?'Leave office / stop':'Confirm I am in the office';
 for(const m of ['auto','boost','off']){const b=$(m);b.disabled=!test||(m==='boost'&&(c.holiday||d.fault));b.classList.toggle('selected',test&&s.mode===m);b.setAttribute('aria-pressed',test&&s.mode===m);}
 $('minus').disabled=$('plus').disabled=c.eco;
 $('readySummary').textContent='Ready by '+fmt(c.start);$('offSummary').textContent='Off at '+fmt(c.end);
 for(const e of document.querySelectorAll('[data-day]')){const on=c.days.includes(Number(e.dataset.day));e.classList.toggle('on',on);if(e.tagName==='BUTTON')e.setAttribute('aria-pressed',on)}
 $('plugStatus').textContent=plug?'Checked · '+snapshot.plug:checked?'Unavailable':'Not connected';
 $('sensorStatus').textContent=valid?'Checked':checked?'Unavailable':'Not connected';
 $('deviceCount').textContent=(Number(!!plug)+Number(!!valid))+' / 2 checked';
 $('testBanner').hidden=$('testControls').hidden=!test;$('testMode').checked=test;
 $('simtime').value=fmt(s.minute);$('simday').value=s.day;$('simlabel').textContent=s.temp.toFixed(1)+'°C';
 $('learning').textContent=test&&testRate?'Test lead '+E.lead(cfg,s.temp)+' min.':'No verified warm-up samples yet.';
 $('scheduleError').textContent=c.start>=c.end?'End must be after start. Schedule disabled.':'';
 const cost=E.cost(used,c.watts,c.tariff);$('runtime').textContent=test?used+'m':'—';$('energy').textContent=test?cost.kwh.toFixed(2)+' kWh':'—';$('cost').textContent=test?'£'+cost.pounds.toFixed(2):'—';
 $('histText').textContent=test?history.length+' simulated samples':'No verified temperature history yet.';$('chart').hidden=$('clearHistory').hidden=!test;
 if(test){let g=$('chart').getContext('2d');g.clearRect(0,0,640,240);g.strokeStyle='#a3ecda';g.lineWidth=4;g.beginPath();history.forEach((p,i)=>{let x=20+600*i/Math.max(1,history.length-1),y=220-200*p.temp/45;if(i)g.lineTo(x,y);else{g.moveTo(x,y);if(history.length===1)g.lineTo(x+2,y)}});g.stroke()}
 persist();send({source:test?'test':checked?'read':'offline',value:value==='—'?'—':value+'°C',status:test?state:checked?'Checked '+snapshot.checkedAt:'Not connected',target:d.goal.toFixed(1)+'°C',mode:test?s.mode:'Not armed',cost:test?'£'+cost.pounds.toFixed(2):'—'});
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
function paintGoogle(){let count=checks.filter(k=>googleChecks[k]).length;$('googleProgress').textContent=count+' / 7 manual checks complete. '+(count===7?'Compatibility reported by you; direct app connection still pending.':'Complete these as your kit arrives.');persist();}
for(const k of checks){$(k).checked=googleChecks[k];$(k).onchange=()=>{googleChecks[k]=$(k).checked;paintGoogle()};}
for(const b of document.querySelectorAll('[data-launch]'))b.onclick=()=>{if(window.AndroidClimate?.openSetupApp)window.AndroidClimate.openSetupApp(b.dataset.launch);else $('googleProgress').textContent='Open the corresponding app on Android.';};
paintGoogle();go('home');render();

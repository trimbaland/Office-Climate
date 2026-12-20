(function(){'use strict';
const E=OfficeEnergy,$=id=>document.getElementById(id),key='office-energy-v1';
let raw={};try{raw=JSON.parse(localStorage.getItem(key)||'{}')||{}}catch{}
let config=E.cleanSettings(raw.config),entries={},reconstructed=E.retainHistory({},raw.reconstructed);
let historyMarker='';
for(const [day,val] of Object.entries(raw.entries||{})){if(E.validDay(day)&&val&&E.manualEntry(val.kind,val.value))entries[day]=val}
let period='week',lastPaint='';
const money=n=>n===null?'—':new Intl.NumberFormat('en-GB',{style:'currency',currency:'GBP'}).format(n);
const duration=n=>{const m=Math.round(n*60);return Math.floor(m/60)+'h '+String(m%60).padStart(2,'0')+'m'};
const labelDay=d=>new Date(d+'T12:00:00Z').toLocaleDateString('en-GB',{weekday:'short',day:'numeric',month:'short',timeZone:'Europe/London'});
function getLedger(){try{return JSON.parse(window.AndroidClimate?.energyHistory?.()||'{}')||{}}catch{return {}}}
function persist(){try{localStorage.setItem(key,JSON.stringify({config,entries,reconstructed}));return true}catch{return false}}
function historicLedger(today){
 // The native list can contain data not yet merged into the WebView.
 // Only the saved Google Home list is read, never the manual/simulated list.
 let native=[];try{const x=JSON.parse(window.AndroidClimate?.googleHistory?.()||'[]');if(Array.isArray(x))native=x}catch{}
 let web=[];try{if(typeof googleHistory!=='undefined'&&Array.isArray(googleHistory))web=googleHistory}catch{}
 const samples=[...native,...web],marker=JSON.stringify([today,samples]);
 if(marker!==historyMarker){
  historyMarker=marker;
  const next=E.retainHistory(reconstructed,E.reconstruct(samples),today);
  if(JSON.stringify(next)!==JSON.stringify(reconstructed)){reconstructed=next;persist()}
 }
 return E.selectLedger(getLedger(),reconstructed);
}
function describe(r){
 if(r.source==='missing')return 'No usable on/off intervals · daily cost unknown';
 if(r.source==='meter')return r.kwh.toFixed(2)+' kWh · entered meter reading';
 if(r.source==='plugRuntime')return duration(r.runtime)+' · entered socket runtime at rated power';
 if(r.source==='runtime')return duration(r.runtime)+' · entered runtime at rated power';
 return (r.runtime===0?'No plug-on time seen':duration(r.runtime)+' estimated plug-on time')+' · sampled intervals only';
}
function intervalNote(r,now){
 const c=E.coverage(r,now);
 return duration(c.covered)+' of '+duration(c.elapsed)+' monitored ('+Math.round(c.percent)+'%)';
}
function detailText(r,now){
 return describe(r)+(E.isPartial(r)?' · '+intervalNote(r,now)+' · full-day cost unknown':'');
}
function paint(force=false){
 const now=Date.now(),today=E.dayKey(now),ledger=historicLedger(today),r=E.daily(today,ledger,entries,config);
 const marker=JSON.stringify([today,Math.floor(now/60000),ledger.days,entries,config,period]);
 if(!force&&marker===lastPaint)return;lastPaint=marker;
 const wk=E.dates(today,'week').map(d=>E.daily(d,ledger,entries,config));
 const mo=E.dates(today,'month').map(d=>E.daily(d,ledger,entries,config));
 $('energyHomeCost').textContent=$('energyToday').textContent=E.displayCost(r);
 $('energyHomeDetail').textContent=$('energyTodayDetail').textContent=detailText(r,now);
 $('energyBasis').textContent='Russell Hobbs RHCVH4002 · '+E.profile(config.watts)+' '+config.watts.toLocaleString('en-GB')+'W · '+(E.hourly(config)*100).toFixed(2)+'p per plug-on hour ('+config.tariff.toFixed(2)+'p/kWh)';
 $('energyWeek').textContent=E.periodCost(wk);$('energyMonth').textContent=E.periodCost(mo);
 $('energyRangeWeek').setAttribute('aria-pressed',String(period==='week'));
 $('energyRangeMonth').setAttribute('aria-pressed',String(period==='month'));
 const rows=period==='week'?wk:mo,missing=rows.filter(r=>r.source==='missing'||E.isPartial(r)).length;
 $('energyDaysCount').textContent=missing+' of '+rows.length+' days incomplete';
 const host=$('energyDailyList');host.replaceChildren();
 for(const r of [...rows].reverse()){
  const button=document.createElement('button');button.type='button';button.className='energy-day';button.dataset.source=r.source;
  const header=document.createElement('span');header.className='row';
  const date=document.createElement('span');date.textContent=r.day===today?'Today · '+labelDay(r.day):labelDay(r.day);
  const value=document.createElement('strong');value.className='energy-value'+(E.displayCost(r)==='—'?' unknown':'');value.textContent=E.displayCost(r);
  header.append(date,value);button.append(header);
  const detail=document.createElement('span');detail.className='energy-runtime';detail.textContent=describe(r);button.append(detail);
  if(E.isPartial(r)){
   const status=document.createElement('span');status.className='energy-unknown';status.textContent='Full-day cost unknown'+(r.pounds>0?' · figure above is partial':'');button.append(status);
   const c=E.coverage(r,now),coverage=document.createElement('span');coverage.className='small';coverage.textContent=intervalNote(r,now)+(r.source==='history'?' · recovered history':'');button.append(coverage);
   const track=document.createElement('span');track.className='energy-track';track.setAttribute('aria-hidden','true');
   const fill=document.createElement('span');fill.className='energy-fill';fill.style.width=c.percent+'%';track.append(fill);button.append(track);
  }
  button.onclick=()=>openEntry(r.day);host.append(button);
 }
 $('energyDate').max=today;$('energyDate').min=E.shift(today,-89);
}
function setKind(){
 const meter=$('energyKind').value==='meter';
 $('energyRuntimeFields').hidden=meter;$('energyMeterField').hidden=!meter;
}
function editDay(){
 const entry=entries[$('energyDate').value];
 $('energyKind').value=entry?.kind||'plugRuntime';setKind();
 const m=entry&&entry.kind!=='meter'?Math.round(entry.value*60):null;
 $('energyHours').value=m===null?'':String(Math.floor(m/60));$('energyMinutes').value=m===null?'':String(m%60);
 $('energyValue').value=entry?.kind==='meter'?String(entry.value):'';
 $('energyDelete').hidden=!entry;$('energyMessage').textContent='';
}
function openEntry(day){$('energyEntry').open=true;$('energyDate').value=day;editDay();$('energyEntry').scrollIntoView({block:'start',behavior:'auto'})}
$('energyRangeWeek').onclick=()=>{period='week';paint(true)};
$('energyRangeMonth').onclick=()=>{period='month';paint(true)};
$('energyDate').value=E.dayKey();$('energyDate').onchange=editDay;
$('energyKind').onchange=()=>{setKind();$('energyValue').value='';$('energyHours').value='';$('energyMinutes').value=''};
$('energyTariff').value=config.tariff;$('energyWatts').value=config.watts;
$('energyPower').value=[750,1250,2000].includes(config.watts)?String(config.watts):'custom';
$('energyCustomPower').hidden=$('energyPower').value!=='custom';
$('energyPower').onchange=()=>{$('energyCustomPower').hidden=$('energyPower').value!=='custom';if($('energyPower').value!=='custom')$('energyWatts').value=$('energyPower').value};
$('energySaveSettings').onclick=()=>{
 const rawRate=$('energyTariff').value,rawPower=$('energyPower').value==='custom'?$('energyWatts').value:$('energyPower').value,tariff=Number(rawRate),watts=Number(rawPower);
 if(!rawRate||!rawPower||!Number.isFinite(tariff)||tariff<0||tariff>200||!Number.isFinite(watts)||watts<1||watts>3000){$('energySettingsMessage').textContent='Enter a rate from 0–200p and power from 1–3000 W.';return}
 const old=config;config={tariff,watts};
 if(!persist()){config=old;$('energySettingsMessage').textContent='Settings could not be saved.';return}
 $('energySettingsMessage').textContent='Saved. All costs recalculated at this rate and power.';paint(true);
};
$('energySave').onclick=()=>{
 const day=$('energyDate').value,today=E.dayKey(),kind=$('energyKind').value,n=$('energyValue').value,h=$('energyHours').value,m=$('energyMinutes').value;
 const hours=Number(h||0),minutes=Number(m||0),runtime=h!==''||m!==''?Number.isInteger(hours)&&Number.isInteger(minutes)&&hours>=0&&minutes>=0&&minutes<60?hours+minutes/60:NaN:NaN;
 const entry=E.manualEntry(kind,kind==='meter'?(n===''?NaN:Number(n)):runtime);
 if(!E.validDay(day)||day>today||day<E.shift(today,-89)||!entry||(kind!=='meter'&&entry.value>E.elapsedHours(day)+1/60)){ $('energyMessage').textContent='Enter a valid date and reading within the shown range.';return}
 const before=entries[day];entries[day]=entry;
 if(!persist()){if(before)entries[day]=before;else delete entries[day];$('energyMessage').textContent='Reading could not be saved.';return}
 $('energyDelete').hidden=false;$('energyMessage').textContent='Saved. This replaces the partial estimate for the day.';paint(true);
};
$('energyDelete').onclick=()=>{
 const day=$('energyDate').value;if(!entries[day])return;const before=entries[day];delete entries[day];
 if(!persist()){entries[day]=before;$('energyMessage').textContent='Reading could not be removed.';return}
 editDay();$('energyMessage').textContent='Removed. Using sampled data if available.';paint(true);
};
for(const button of document.querySelectorAll('[data-tab="energy"],[data-go="energy"]'))button.addEventListener('click',()=>paint(true));
editDay();paint(true);
setInterval(()=>{if(!document.hidden)paint()},15000);
document.addEventListener('visibilitychange',()=>{if(!document.hidden)paint(true)});
})();

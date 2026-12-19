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
 if(r.source==='missing')return 'No readings';
 if(r.source==='meter')return r.kwh.toFixed(2)+' kWh · meter entry';
 if(r.source==='runtime')return duration(r.runtime)+' runtime · estimate';
 return duration(r.runtime)+' estimated plug on · '+duration(r.covered)+' sampled'+(r.source==='history'?' · from history':'');
}
function paint(force=false){
 const today=E.dayKey(),ledger=historicLedger(today),r=E.daily(today,ledger,entries,config);
 const marker=JSON.stringify([today,ledger.days,entries,config,period]);
 if(!force&&marker===lastPaint)return;lastPaint=marker;
 const wk=E.dates(today,'week').map(d=>E.daily(d,ledger,entries,config));
 const mo=E.dates(today,'month').map(d=>E.daily(d,ledger,entries,config));
 const w=E.summarize(wk),m=E.summarize(mo);
 $('energyHomeCost').textContent=$('energyToday').textContent=money(r.pounds);
 $('energyHomeDetail').textContent=$('energyTodayDetail').textContent=describe(r);
 $('energyWeek').textContent=money(w.total);$('energyMonth').textContent=money(m.total);
 $('energyRangeWeek').setAttribute('aria-pressed',String(period==='week'));
 $('energyRangeMonth').setAttribute('aria-pressed',String(period==='month'));
 const rows=period==='week'?wk:mo,summary=period==='week'?w:m;
 $('energyDaysCount').textContent=summary.count+' / '+rows.length+' days logged';
 const host=$('energyDailyList'),max=Math.max(.001,...rows.map(r=>r.pounds??0));host.replaceChildren();
 for(const r of [...rows].reverse()){
  const button=document.createElement('button');button.type='button';button.className='energy-day';button.dataset.source=r.source;
  const header=document.createElement('span');header.className='row';
  const date=document.createElement('span');date.textContent=r.day===today?'Today · '+labelDay(r.day):labelDay(r.day);
  const value=document.createElement('strong');value.textContent=money(r.pounds);
  header.append(date,value);
  const detail=document.createElement('span');detail.className='small';detail.textContent=describe(r);
  const track=document.createElement('span');track.className='energy-track';track.setAttribute('aria-hidden','true');
  const fill=document.createElement('span');fill.className='energy-fill';fill.style.width=(r.pounds===null?0:100*r.pounds/max)+'%';track.append(fill);
  button.append(header,detail,track);button.onclick=()=>openEntry(r.day);host.append(button);
 }
 $('energyDate').max=today;$('energyDate').min=E.shift(today,-89);
}
function setKind(){
 const meter=$('energyKind').value==='meter';
 $('energyEntryLabel').textContent=meter?'Energy used (kWh)':'Runtime (hours)';
 $('energyValue').max=meter?'75':'25';
}
function editDay(){
 const entry=entries[$('energyDate').value];
 $('energyKind').value=entry?.kind||'runtime';setKind();$('energyValue').value=entry?String(entry.value):'';
 $('energyDelete').hidden=!entry;$('energyMessage').textContent='';
}
function openEntry(day){$('energyEntry').open=true;$('energyDate').value=day;editDay();$('energyEntry').scrollIntoView({block:'start',behavior:'auto'})}
$('energyRangeWeek').onclick=()=>{period='week';paint(true)};
$('energyRangeMonth').onclick=()=>{period='month';paint(true)};
$('energyDate').value=E.dayKey();$('energyDate').onchange=editDay;
$('energyKind').onchange=()=>{setKind();$('energyValue').value=''};
$('energyTariff').value=config.tariff;$('energyWatts').value=config.watts;
$('energySaveSettings').onclick=()=>{
 const rawRate=$('energyTariff').value,rawPower=$('energyWatts').value,tariff=Number(rawRate),watts=Number(rawPower);
 if(!rawRate||!rawPower||!Number.isFinite(tariff)||tariff<0||tariff>200||!Number.isFinite(watts)||watts<1||watts>3000){$('energySettingsMessage').textContent='Enter a rate from 0–200p and power from 1–3000 W.';return}
 const old=config;config={tariff,watts};
 if(!persist()){config=old;$('energySettingsMessage').textContent='Settings could not be saved.';return}
 $('energySettingsMessage').textContent='Saved. All costs recalculated at this rate and power.';paint(true);
};
$('energySave').onclick=()=>{
 const day=$('energyDate').value,today=E.dayKey(),n=$('energyValue').value,entry=E.manualEntry($('energyKind').value,n===''?NaN:Number(n));
 if(!E.validDay(day)||day>today||day<E.shift(today,-89)||!entry){$('energyMessage').textContent='Enter a valid date and reading within the shown range.';return}
 const before=entries[day];entries[day]=entry;
 if(!persist()){if(before)entries[day]=before;else delete entries[day];$('energyMessage').textContent='Reading could not be saved.';return}
 $('energyDelete').hidden=false;$('energyMessage').textContent='Saved. This replaces the sampled estimate for the day.';paint(true);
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

(function(root){'use strict';
const HOUR=3600000,MAX_HISTORY_GAP=30*60000,defaults={watts:1250,tariff:23.72};
const ukDate=new Intl.DateTimeFormat('en-GB',{timeZone:'Europe/London',year:'numeric',month:'2-digit',day:'2-digit'});
function dayKey(ms=Date.now()){
 const parts=ukDate.formatToParts(new Date(ms));
 const val=t=>parts.find(p=>p.type===t).value;return val('year')+'-'+val('month')+'-'+val('day');
}
function shift(day,days){const d=new Date(day+'T12:00:00Z');d.setUTCDate(d.getUTCDate()+days);return d.toISOString().slice(0,10)}
function validDay(x){return typeof x==='string'&&/^\d{4}-\d{2}-\d{2}$/.test(x)&&!isNaN(Date.parse(x))&&new Date(x+'T12:00:00Z').toISOString().slice(0,10)===x}
function dates(today,period){
 const start=period==='month'?today.slice(0,7)+'-01':shift(today,-6);
 let days=[];for(let d=start;d<=today;d=shift(d,1))days.push(d);return days;
}
function cleanSettings(raw){const x=raw||{};return {watts:Number.isFinite(x.watts)&&x.watts>=1&&x.watts<=3000?x.watts:defaults.watts,tariff:Number.isFinite(x.tariff)&&x.tariff>=0&&x.tariff<=200?x.tariff:defaults.tariff}}
function manualEntry(kind,value){return ['runtime','plugRuntime','meter'].includes(kind)&&typeof value==='number'&&Number.isFinite(value)&&value>=0&&value<=(kind==='meter'?75:25)?{kind,value}:null}
// The UK's midnight shifts with BST; use the actual day length, not always 24h.
const midnightCache=new Map();
function midnight(day){
 if(midnightCache.has(day))return midnightCache.get(day);
 const utc=Date.parse(day+'T00:00:00Z');let lo=utc-2*HOUR,hi=utc+2*HOUR;
 while(hi-lo>1){const mid=Math.floor((lo+hi)/2);if(dayKey(mid)<day)lo=mid;else hi=mid;}
 midnightCache.set(day,hi);return hi;
}
function elapsedHours(day,now=Date.now()){
 const from=midnight(day),to=midnight(shift(day,1));
 return Math.max(0,Math.min(now,to)-from)/HOUR;
}
function coverage(row,now=Date.now()){
 const elapsed=elapsedHours(row.day,now),covered=Math.max(0,Math.min(elapsed,row.covered||0));
 return {elapsed,covered,missing:Math.max(0,elapsed-covered),percent:elapsed>0?100*covered/elapsed:0};
}
function hourly(settings){const s=cleanSettings(settings);return s.watts/1000*s.tariff/100}
function profile(w){return w===750?'Low':w===1250?'Medium':w===2000?'High':'Custom'}
function isPartial(row){return ['sampled','history'].includes(row.source)}
function displayCost(row){
 if(row.source==='missing'||row.pounds===null||isPartial(row)&&row.pounds===0)return '—';
 return (row.source==='meter'?'':'≈')+'£'+row.pounds.toFixed(2);
}
function periodCost(rows){
 const known=rows.filter(r=>r.pounds!==null),partial=rows.some(r=>r.source==='missing'||isPartial(r));
 if(!known.length)return '—';
 const value=known.reduce((s,r)=>s+r.pounds,0);
 return value===0&&partial?'—':(partial||known.some(r=>r.source!=='meter')?'≈':'')+'£'+value.toFixed(2);
}
// Reconstruct from actual saved Google Home plug snapshots, never from temperatures,
// schedules, manual observations or simulation. Unlike the live ledger, old history
// cannot reveal failed checks or unobserved transitions, so identify it separately.
function reconstruct(samples,now=Date.now()){
 const byTime=new Map(),days={},cutoff=shift(dayKey(now),-89);
 for(const x of Array.isArray(samples)?samples:[]){
  if(!x||x.source!=='google'||!Number.isSafeInteger(x.at)||x.at<=0||x.at>now+60000||dayKey(x.at)<cutoff)continue;
  const state=['on','off'].includes(x.plug)?x.plug:'unknown';
  const previous=byTime.get(x.at);
  byTime.set(x.at,previous===undefined||previous===state?state:'unknown');
 }
 function add(from,until,on){
  if(until<=from)return;
  const day=dayKey(from),endDay=dayKey(until-1);
  if(day!==endDay){
   let left=from,right=until;
   while(right-left>1){const mid=Math.floor((left+right)/2);if(dayKey(mid)===day)left=mid;else right=mid;}
   add(from,right,on);add(right,until,on);return;
  }
  const row=days[day]||(days[day]={onMs:0,coveredMs:0,source:'history'});
  row.coveredMs+=until-from;if(on)row.onMs+=until-from;
 }
 const ordered=[...byTime.entries()].sort((a,b)=>a[0]-b[0]);
 for(let i=1;i<ordered.length;i++){
  const [a,sa]=ordered[i-1],[b,sb]=ordered[i];
  if(sa==='unknown'||sb==='unknown'||b-a>MAX_HISTORY_GAP||b<=a)continue;
  if(sa===sb)add(a,b,sa==='on');else{
   const mid=a+Math.floor((b-a)/2);add(a,mid,sa==='on');add(mid,b,sb==='on');
  }
 }
 return days;
}
function validRow(x){
 return !!x&&Number.isFinite(x.onMs)&&Number.isFinite(x.coveredMs)&&x.onMs>=0&&x.coveredMs>0&&x.onMs<=x.coveredMs&&x.coveredMs<=25*HOUR;
}
// Save the most complete reconstruction per day, even after the history
// tab's bounded rolling sample list drops older readings. Never sum two
// aggregates for the same date: their time intervals can overlap.
function retainHistory(previous,incoming,today=dayKey()){
 const out={},cutoff=shift(today,-89);
 for(const rows of [previous,incoming]){
  for(const [day,row] of Object.entries(rows||{})){
   if(!validDay(day)||day<cutoff||day>today||!validRow(row))continue;
   if(!out[day]||row.coveredMs>out[day].coveredMs)out[day]={onMs:row.onMs,coveredMs:row.coveredMs,source:'history'};
  }
 }
 return out;
}
function selectLedger(native,history){
 const days={};
 for(const [day,row] of Object.entries(native?.days||{}))if(validDay(day)&&validRow(row))days[day]={onMs:row.onMs,coveredMs:row.coveredMs,source:'sampled'};
 for(const [day,row] of Object.entries(history||{}))if(validDay(day)&&validRow(row)&&(!days[day]||row.coveredMs>days[day].coveredMs))days[day]={onMs:row.onMs,coveredMs:row.coveredMs,source:'history'};
 return {days};
}
function daily(day,ledger,entries,settings){
 const s=cleanSettings(settings),entry=entries&&entries[day],valid=entry&&manualEntry(entry.kind,entry.value);
 if(valid){
  const kwh=valid.kind==='meter'?valid.value:valid.value*s.watts/1000;
  return {day,kwh,pounds:kwh*s.tariff/100,runtime:valid.kind==='meter'?null:valid.value,covered:null,source:valid.kind};
 }
 const x=ledger?.days?.[day],on=x?.onMs,covered=x?.coveredMs;
 if(!validRow(x))return {day,kwh:null,pounds:null,runtime:null,covered:null,source:'missing'};
 const hours=on/HOUR,kwh=hours*s.watts/1000;return {day,kwh,pounds:kwh*s.tariff/100,runtime:hours,covered:covered/HOUR,source:x.source==='history'?'history':'sampled'};
}
function summarize(rows){const found=rows.filter(x=>x.pounds!==null);return {count:found.length,total:found.length?found.reduce((s,r)=>s+r.pounds,0):null,kwh:found.length?found.reduce((s,r)=>s+r.kwh,0):null,estimated:found.some(x=>x.source!=='meter')}}
const api={defaults,dayKey,shift,validDay,dates,cleanSettings,manualEntry,elapsedHours,coverage,hourly,profile,isPartial,displayCost,periodCost,reconstruct,retainHistory,selectLedger,daily,summarize};
if(typeof module==='object'&&module.exports)module.exports=api;else root.OfficeEnergy=api;
})(typeof globalThis==='object'?globalThis:this);

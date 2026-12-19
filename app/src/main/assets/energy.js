(function(root){'use strict';
const HOUR=3600000,defaults={watts:1250,tariff:23.72};
function dayKey(ms=Date.now()){
 const parts=new Intl.DateTimeFormat('en-GB',{timeZone:'Europe/London',year:'numeric',month:'2-digit',day:'2-digit'}).formatToParts(new Date(ms));
 const val=t=>parts.find(p=>p.type===t).value;return val('year')+'-'+val('month')+'-'+val('day');
}
function shift(day,days){const d=new Date(day+'T12:00:00Z');d.setUTCDate(d.getUTCDate()+days);return d.toISOString().slice(0,10)}
function validDay(x){return typeof x==='string'&&/^\d{4}-\d{2}-\d{2}$/.test(x)&&!isNaN(Date.parse(x))&&new Date(x+'T12:00:00Z').toISOString().slice(0,10)===x}
function dates(today,period){
 const start=period==='month'?today.slice(0,7)+'-01':shift(today,-6);
 let days=[];for(let d=start;d<=today;d=shift(d,1))days.push(d);return days;
}
function cleanSettings(raw){const x=raw||{};return {watts:Number.isFinite(x.watts)&&x.watts>=1&&x.watts<=3000?x.watts:defaults.watts,tariff:Number.isFinite(x.tariff)&&x.tariff>=0&&x.tariff<=200?x.tariff:defaults.tariff}}
function manualEntry(kind,value){return ['runtime','meter'].includes(kind)&&typeof value==='number'&&Number.isFinite(value)&&value>=0&&value<=(kind==='runtime'?25:75)?{kind,value}:null}
function daily(day,ledger,entries,settings){
 const s=cleanSettings(settings),entry=entries&&entries[day],valid=entry&&manualEntry(entry.kind,entry.value);
 if(valid){
  const kwh=valid.kind==='meter'?valid.value:valid.value*s.watts/1000;
  return {day,kwh,pounds:kwh*s.tariff/100,runtime:valid.kind==='runtime'?valid.value:null,covered:null,source:valid.kind};
 }
 const x=ledger?.days?.[day],on=x?.onMs,covered=x?.coveredMs;
 if(!Number.isFinite(on)||!Number.isFinite(covered)||on<0||covered<=0||on>covered||covered>25*HOUR)return {day,kwh:null,pounds:null,runtime:null,covered:null,source:'missing'};
 const hours=on/HOUR,kwh=hours*s.watts/1000;return {day,kwh,pounds:kwh*s.tariff/100,runtime:hours,covered:covered/HOUR,source:'sampled'};
}
function summarize(rows){const found=rows.filter(x=>x.pounds!==null);return {count:found.length,total:found.length?found.reduce((s,r)=>s+r.pounds,0):null,kwh:found.length?found.reduce((s,r)=>s+r.kwh,0):null,estimated:found.some(x=>x.source!=='meter')}}
const api={defaults,dayKey,shift,validDay,dates,cleanSettings,manualEntry,daily,summarize};
if(typeof module==='object'&&module.exports)module.exports=api;else root.OfficeEnergy=api;
})(typeof globalThis==='object'?globalThis:this);

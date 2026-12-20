const test=require('node:test'),a=require('node:assert/strict'),fs=require('node:fs'),E=require('../app/src/main/assets/energy.js');
const day='2026-12-19',ledger={days:{[day]:{onMs:4*3600000,coveredMs:8*3600000}}};
test('1250W at 23.72p calculates actual arithmetic from sampled hours',()=>{const x=E.daily(day,ledger,{},E.defaults);a.equal(x.kwh,5);a.equal(x.pounds,1.186);a.equal(x.covered,8);a.equal(x.source,'sampled')});
test('no history is unknown, sampled off is zero but partial',()=>{a.equal(E.daily(day,{},{}).pounds,null);const x=E.daily(day,{days:{[day]:{onMs:0,coveredMs:900000}}},{});a.equal(x.pounds,0);a.equal(x.covered,.25)});
test('measured energy replaces rather than adds; observed runtime can override with 0',()=>{a.equal(E.daily(day,ledger,{[day]:{kind:'meter',value:2}}).pounds,.4744);a.equal(E.daily(day,ledger,{[day]:{kind:'runtime',value:0}}).pounds,0)});
test('invalid and out-of-range source data rejected',()=>{a.equal(E.daily(day,{days:{[day]:{onMs:5,coveredMs:4}}},{}).pounds,null);a.equal(E.manualEntry('runtime',-1),null);a.equal(E.manualEntry('runtime',26),null);a.equal(E.manualEntry('meter',NaN),null);a.equal(E.validDay('2026-02-31'),false)});
test('periods and local UK dates, including summer midnight',()=>{a.equal(E.dayKey(Date.parse('2026-07-01T23:30:00Z')),'2026-07-02');a.equal(E.dayKey(Date.parse('2026-12-19T23:30:00Z')),day);a.equal(E.dates(day,'week').length,7);a.equal(E.dates(day,'month').length,19);a.deepEqual(E.dates('2027-01-01','week'),['2026-12-26','2026-12-27','2026-12-28','2026-12-29','2026-12-30','2026-12-31','2027-01-01'])});
test('totals exclude missing values instead of treating all as zero',()=>{const empty=E.daily(day,{},{}),known=E.daily(day,ledger,{});a.equal(E.summarize([empty]).total,null);a.equal(E.summarize([empty,known]).count,1);a.equal(E.summarize([empty,known]).total,known.pounds)});
test('energy view includes all JS references; automatic energy reads cannot send commands',()=>{const base='app/src/main/',h=fs.readFileSync(base+'assets/index.html','utf8'),ui=fs.readFileSync(base+'assets/energy-ui.js','utf8'),native=fs.readFileSync(base+'java/com/officeclimate/EnergyLedger.kt','utf8'),sync=fs.readFileSync(base+'java/com/officeclimate/HomeDashboardSync.kt','utf8');for(const m of ui.matchAll(/\$\('([^']+)'\)/g))a.ok(h.includes('id="'+m[1]+'"'),m[1]);a.ok(h.includes('data-tab="energy"'));a.ok(ui.includes('energyHistory'));a.ok(!native.includes('com.google.home'));a.ok(sync.includes('EnergyLedger.record(c,value)'));a.ok(sync.includes('EnergyLedger.breakChain(c)'));a.ok(native.includes('at - previous <= MAX_GAP'));a.ok(native.includes('Europe/London'))});
const ts=s=>Date.parse(s),point=(at,plug,source='google')=>({at:ts(at),plug,source});
const now=ts('2026-12-19T21:00:00Z');
test('existing real Google Home snapshots reconstruct earlier daily costs, including midpoint transition',()=>{
 const rows=E.reconstruct([point('2026-12-15T08:00:00Z','on'),point('2026-12-15T08:15:00Z','on'),point('2026-12-15T08:30:00Z','off')],now);
 const x=E.daily('2026-12-15',E.selectLedger({},rows),{});
 a.equal(x.runtime,.375);a.equal(x.covered,.5);a.equal(x.source,'history');a.ok(Math.abs(x.pounds-.1111875)<1e-9);
});
test('deduplicate duplicate snapshots, reject conflicting duplicate states, ignore simulation and manual',()=>{
 const p=point('2026-12-15T08:00:00Z','on'),q=point('2026-12-15T08:15:00Z','on');
 const row=E.reconstruct([q,p,q,p],now)['2026-12-15'];a.equal(row.onMs,900000);a.equal(row.coveredMs,900000);
 a.deepEqual(E.reconstruct([p,{...p,plug:'off'},q],now),{});
 a.deepEqual(E.reconstruct([p,{...q,source:'manual'},{...q,source:'test'}],now),{});
});
test('unknown or delayed observations are not treated as off or on; singleton is not runtime',()=>{
 const p=point('2026-12-15T08:00:00Z','on');
 a.deepEqual(E.reconstruct([p],now),{});
 a.deepEqual(E.reconstruct([p,point('2026-12-15T08:15:00Z','unknown'),point('2026-12-15T08:30:00Z','on')],now),{});
 a.deepEqual(E.reconstruct([p,point('2026-12-15T08:31:00Z','on')],now),{});
});
test('split estimated hours correctly across UK midnight, including British Summer Time',()=>{
 const rows=E.reconstruct([point('2026-07-01T22:50:00Z','on'),point('2026-07-01T23:10:00Z','on')],ts('2026-07-02T00:00:00Z'));
 a.equal(rows['2026-07-01'].onMs,600000);a.equal(rows['2026-07-02'].onMs,600000);
});
test('import retains most complete previous estimate after rolling history evicts points, no summing overlap',()=>{
 const old={'2026-12-15':{onMs:900000,coveredMs:1800000}},smaller={'2026-12-15':{onMs:300000,coveredMs:600000}};
 const retained=E.retainHistory(old,smaller,day);a.equal(retained['2026-12-15'].coveredMs,1800000);
 const native={days:{'2026-12-15':{onMs:500000,coveredMs:1800000},'2026-12-16':{onMs:0,coveredMs:900000}}};
 const combined=E.selectLedger(native,retained);
 a.equal(combined.days['2026-12-15'].onMs,500000);a.equal(combined.days['2026-12-15'].source,'sampled');
 a.equal(combined.days['2026-12-16'].coveredMs,900000);
 a.equal(E.selectLedger({days:smaller},retained).days['2026-12-15'].coveredMs,1800000);
});
test('manual overrides remain authoritative on reconstructed days',()=>{
 const h={'2026-12-15':{onMs:900000,coveredMs:1800000,source:'history'}};
 const x=E.daily('2026-12-15',E.selectLedger({},h),{'2026-12-15':{kind:'meter',value:2}},E.defaults);a.equal(x.source,'meter');a.equal(x.pounds,.4744)
});
test('screenshot discrepancy: Wednesday monitored longer but socket on shorter; cost at full medium power',()=>{
 const wed='2026-12-16',thu='2026-12-17',l={days:{[wed]:{onMs:56*60000,coveredMs:392*60000},[thu]:{onMs:85*60000,coveredMs:303*60000}}};
 const w=E.daily(wed,l,{}),t=E.daily(thu,l,{});
 a.equal(E.displayCost(w),'≈£0.28');a.equal(E.displayCost(t),'≈£0.42');
 a.equal(Math.round(E.coverage(w,now).percent),27);a.equal(Math.round(E.coverage(t,now).percent),21);
 a.ok(E.coverage(w,now).missing>17);a.equal(E.hourly(E.defaults),.2965);
 a.equal(E.profile(1250),'Medium');
});
test('zero within incomplete coverage is not shown as a free full day',()=>{
 const r=E.daily(day,{days:{[day]:{onMs:0,coveredMs:3000000}}},{});
 a.equal(E.displayCost(r),'—');a.equal(E.periodCost([r]),'—');
 const m=E.daily(day,{}, {[day]:{kind:'plugRuntime',value:0}});
 a.equal(E.displayCost(m),'≈£0.00');a.equal(E.periodCost([m]),'≈£0.00');
});
test('complete entered socket runtime replaces incomplete estimates and uses medium at full wattage',()=>{
 const r=E.daily(day,ledger,{[day]:{kind:'plugRuntime',value:4}},E.defaults);
 a.equal(r.pounds,1.186);a.equal(r.source,'plugRuntime');a.equal(r.runtime,4);a.equal(E.displayCost(r),'≈£1.19');
 const m=E.daily(day,ledger,{[day]:{kind:'meter',value:2}},E.defaults);a.equal(E.displayCost(m),'£0.47')
});
test('coverage uses UK elapsed day length including daylight saving',()=>{
 a.equal(E.elapsedHours('2026-03-29',ts('2026-03-31T00:00:00Z')),23);
 a.equal(E.elapsedHours('2026-10-25',ts('2026-10-27T00:00:00Z')),25);
 a.equal(E.elapsedHours('2026-12-19',ts('2026-12-19T13:40:00Z')),13+40/60);
});

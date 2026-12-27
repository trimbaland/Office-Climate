const test=require('node:test'),a=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const root='app/src/main/assets/';
function app(bridge){
 const els=new Map();
 const node=()=>{const cls=new Set();return {dataset:{},style:{},cls,classList:{toggle(n,on){on?cls.add(n):cls.delete(n)}},value:'',textContent:'',checked:false,hidden:false,append(){},replaceChildren(){},setAttribute(){},removeAttribute(){},getContext(){return {clearRect(){},beginPath(){},moveTo(){},lineTo(){},stroke(){},setTransform(){},fillText(){},setLineDash(){}}}}};
 const $=id=>{if(!els.has(id))els.set(id,node());return els.get(id)};
 const saved={},ctx=vm.createContext({console,Date,document:{body:node(),getElementById:$,querySelectorAll:()=>[],createElement:node,addEventListener(){}},localStorage:{getItem:k=>saved[k],setItem:(k,v)=>saved[k]=v},setInterval(){},window:{AndroidClimate:bridge}});
 for(const f of ['engine.js','observations.js','google-snapshot.js','ui.js'])vm.runInContext(fs.readFileSync(root+f,'utf8'),ctx,{filename:f});
 return {$,ctx,poll:()=>vm.runInContext('readGoogle()',ctx)};
}
test('holiday button ends a holiday instead of pausing again, and flips back afterwards',()=>{
 const calls=[];let state={cloudMode:'work'};
 const x=app({protectionStatus:()=>JSON.stringify(state),holidayRules(){calls.push('start')},endHoliday(){calls.push('end')},snapshot(){}});
 a.match(x.$('holidayRules').textContent,/Start holiday/);x.$('holidayRules').onclick();
 state={cloudMode:'holiday',holidayRequested:true,holidayConfirmed:true};x.poll();
 a.match(x.$('holidayRules').textContent,/End holiday/);x.$('holidayRules').onclick();
 state={cloudMode:'work',holidayRequested:false};x.poll();x.$('holidayRules').onclick();
 a.deepEqual(calls,['start','end','start']);
});
test('a failed cloud check does not hide End holiday; an incomplete holiday offers Holiday again',()=>{
 let state={cloudMode:'unknown',holidayRequested:true};const x=app({protectionStatus:()=>JSON.stringify(state),snapshot(){}});
 a.match(x.$('holidayRules').textContent,/End holiday/);
 state={cloudMode:'partial',holidayRequested:true};x.poll();a.match(x.$('holidayRules').textContent,/Start holiday/);a.match(x.$('homeCloudMode').textContent,/switch the plug off/);
});
test('repeated identical refresh failures replace the requesting message',()=>{
 let raw={source:'google',ok:true,temperature:20,humidity:50,plug:'off',checkedAtMs:Date.now(),error:'timeout',attemptAtMs:1};
 const x=app({googleSnapshot:()=>JSON.stringify(raw),refreshGoogle(){},snapshot(){}});
 x.$('refreshGoogle').onclick();a.match(x.$('reason').textContent,/Requesting/);
 raw={...raw,attemptAtMs:2};x.poll();a.match(x.$('reason').textContent,/Refresh failed/);
});
test('an offline sensor is labelled as a last known value',()=>{
 const x=app({googleSnapshot:()=>JSON.stringify({source:'google',ok:true,temperature:20,humidity:50,plug:'off',checkedAtMs:Date.now(),sensorOffline:true}),snapshot(){}});
 a.match(x.$('reason').textContent,/sensor is offline/);
});
test('background, manual and opening reads force a fresh value',()=>{
 const d=fs.readFileSync('app/src/main/java/com/officeclimate/HomeDashboardSync.kt','utf8'),c=fs.readFileSync('app/src/main/java/com/officeclimate/OfficeCloud.kt','utf8');
 a.match(c,/\.forceRead\(\)/);a.match(d,/force: Boolean = true/);a.match(d,/force = round\+\+ % 5 == 0/);
});

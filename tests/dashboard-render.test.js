const test=require('node:test'),a=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const root='app/src/main/assets/';
test('dashboard renders actual Google snapshot and widget payload, without simulation',()=>{
 const elements=new Map();
 function node(){return {dataset:{},style:{},classList:{toggle(){}},children:[],value:'',checked:false,hidden:false,append(...x){this.children.push(...x)},replaceChildren(){this.children=[]},setAttribute(){},removeAttribute(){},getContext(){return {clearRect(){},beginPath(){},moveTo(){},lineTo(){},stroke(){}}}}}
 function byId(id){if(!elements.has(id))elements.set(id,node());return elements.get(id);}
 let emitted=[],saved={},now=Date.now(),raw={source:'google',ok:true,temperature:20.1,humidity:66,plug:'off',checkedAtMs:now},nativeHistory=[];
 const context=vm.createContext({console,Date,document:{body:node(),getElementById:byId,querySelectorAll:()=>[],createElement:node,addEventListener(){}},localStorage:{getItem:k=>saved[k],setItem:(k,v)=>saved[k]=v},setInterval(){},window:{AndroidClimate:{googleHistory:()=>JSON.stringify(nativeHistory),googleSnapshot:()=>JSON.stringify(raw),snapshot:s=>emitted.push(JSON.parse(s))}}});
 for(const file of ['engine.js','observations.js','google-snapshot.js','ui.js'])vm.runInContext(fs.readFileSync(root+file,'utf8'),context,{filename:file});
 a.equal(byId('room').textContent,'20.1');a.equal(byId('humidity').textContent,'66%');a.equal(byId('heater').textContent,'Plug off');a.equal(byId('status').textContent,'Google Home');a.equal(byId('temperatureDelta').textContent,'1.1°C above planned target');a.ok(Math.abs(parseFloat(byId('scaleFill').style.width)-60.4)<0.01);a.equal(byId('scaleMarker').style.left,'56%');
 a.equal(emitted.at(-1).source,'google');a.equal(emitted.at(-1).value,'20.1°C');a.equal(emitted.at(-1).checkedAtMs,now);
 a.equal(JSON.parse(saved['office-climate-v4']).googleHistory.length,1);
 raw={...raw,error:'timeout'};vm.runInContext('readGoogle()',context);a.equal(byId('status').textContent,'Cached reading');a.match(byId('reason').textContent,/Refresh failed/);a.match(byId('temperatureDelta').textContent,/Last reading/);
 a.equal(JSON.parse(saved['office-climate-v4']).googleHistory.length,1);
 raw={...raw,error:'',temperature:null,humidity:67};vm.runInContext('readGoogle()',context);a.equal(byId('room').textContent,'—');a.equal(byId('humidity').textContent,'67%');a.equal(byId('scaleFill').style.visibility,'hidden');
 nativeHistory=[{temp:18.4,hum:60,plug:'off',at:now-1800000},{temp:20.1,hum:66,plug:'off',at:now}];vm.runInContext('readGoogle()',context);a.equal(JSON.parse(saved['office-climate-v4']).googleHistory.length,2);
});

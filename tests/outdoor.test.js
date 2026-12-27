const test=require('node:test'),a=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const O=require('../app/src/main/assets/observations.js'),h=fs.readFileSync('tests/holiday-refresh.test.js','utf8');
// Reuse the page stand-in from the holiday tests.
const app=new Function('fs','vm','root',h.slice(h.indexOf('function app'),h.indexOf("test('holiday"))+';return app')(fs,vm,'app/src/main/assets/');
const room={source:'google',ok:true,temperature:17,humidity:50,plug:'off',checkedAtMs:Date.now()};
const bridge=out=>({googleSnapshot:()=>JSON.stringify(room),outdoorStatus:()=>JSON.stringify(out),snapshot(){}});
test('outside temperature, including below zero, is compared with the room',()=>{
 const x=app(bridge({place:'Testville',temperature:-10,feels:-14.2,code:71}));
 a.equal(x.$('outsideTemp').textContent,'-10.0°');a.match(x.$('weatherLine').textContent,/27° warmer than outside/);a.match(x.$('weatherLine').textContent,/Snow, feels like -14°/);
 a.equal(x.$('scaleOut').style.left,'0%');a.equal(x.$('addPlace').hidden,true);
});
test('no town asks for one; an old or failed forecast is never shown as current',()=>{
 let x=app(bridge({place:''}));a.equal(x.$('outsideTemp').textContent,'—');a.equal(x.$('addPlace').hidden,false);a.equal(x.$('weatherLine').hidden,true);
 x=app(bridge({place:'Testville'}));a.equal(x.$('outsideTemp').textContent,'—');a.match(x.$('weatherLine').textContent,/not available/);
});
test('town search handles results, no results and errors, and sends the chosen place',()=>{
 const sent=[];const x=app({...bridge({}),searchPlace:q=>sent.push(q),setPlace:(...p)=>sent.push(p)});
 x.$('placeSearch').value=' York ';x.$('placeFind').onclick();a.deepEqual(sent,['York']);
 x.ctx.window.onPlaces({places:[]});a.match(x.$('placeMessage').textContent,/Nothing found/);
 x.ctx.window.onPlaces({error:'Could not search.'});a.match(x.$('placeMessage').textContent,/Could not search/);
 x.ctx.window.onOutdoor({place:'York',temperature:4.2,code:3});a.equal(x.$('outsideTemp').textContent,'4.2°');
});
test('history keeps outside readings, and older entries without one stay valid',()=>{
 const at=Date.now()-1000;a.equal(O.clean([{temp:17,hum:50,plug:'on',at,out:-3.14}])[0].out,-3.1);a.equal('out' in O.clean([{temp:17,hum:50,plug:'on',at,out:null}])[0],false);
});
test('weather uses the chosen town, not phone location, and cannot stop office readings',()=>{
 const k=fs.readFileSync('app/src/main/java/com/officeclimate/OutdoorWeather.kt','utf8');a.doesNotMatch(fs.readFileSync('app/src/main/AndroidManifest.xml','utf8'),/ACCESS_(FINE|COARSE)_LOCATION/);a.match(k,/https:\/\/api\.open-meteo\.com/);a.match(k,/catch\(_:Exception\)\{\}/);
 for(const f of ['widget','widget_wide','widget_dashboard'])a.match(fs.readFileSync('app/src/main/res/layout/'+f+'.xml','utf8'),/@\+id\/widget_outside/);
});

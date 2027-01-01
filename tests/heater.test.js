const test=require('node:test'),a=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const h=fs.readFileSync('tests/holiday-refresh.test.js','utf8');
const app=new Function('fs','vm','root',h.slice(h.indexOf('function app'),h.indexOf("test('holiday"))+';return app')(fs,vm,'app/src/main/assets/');
function page(plug,extra={}){const calls=[],s={plug,heater:{},at:Date.now(),...extra};const x=app({googleSnapshot:()=>JSON.stringify({source:'google',ok:true,temperature:17,humidity:50,plug:s.plug,checkedAtMs:s.at}),heaterStatus:()=>JSON.stringify(s.heater),heaterOn:m=>calls.push(m),heaterOff:()=>calls.push('off'),snapshot(){}});return {...x,calls,s}}
test('off shows turn on; on shows turn off and when it ends',()=>{
 const x=page('off');a.equal(x.$('heaterStart').hidden,false);a.equal(x.$('heaterOff').hidden,true);
 x.$('heaterOn').onclick();a.deepEqual(x.calls,[60]);a.equal(x.$('heaterOn').disabled,true);a.equal(x.$('heaterOff').hidden,false);
 x.s.plug='on';x.s.heater={until:Date.now()+3600000};x.ctx.window.onHeater({ok:true,message:'Heater is on.'});
 a.match(x.$('heater').textContent,/^On until \d\d:\d\d$/);a.equal(x.$('heaterStart').hidden,true);a.equal(x.$('heaterOff').hidden,false);a.equal(x.$('heaterOff').disabled,false);
 x.$('heaterOff').onclick();a.deepEqual(x.calls,[60,'off']);
});
test('turn off stays available when the plug state is unknown or old',()=>{
 a.equal(page('unknown').$('heaterOff').hidden,false);
 a.equal(page('off',{at:Date.now()-7200000}).$('heaterOff').hidden,false);
});
test('failure is shown and the buttons work again; cancelling clears the message',()=>{
 const x=page('off');x.$('heaterOn').onclick();x.ctx.window.onHeater({ok:false,message:'Could not set the automatic switch-off.'});
 a.match(x.$('heaterMessage').textContent,/Could not set/);a.equal(x.$('heaterOn').disabled,false);
 x.$('heaterOn').onclick();x.ctx.window.onHeater({cancelled:true});a.equal(x.$('heaterMessage').textContent,'');a.equal(x.$('heaterOn').disabled,false);
});

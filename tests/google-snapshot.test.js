const {test}=require('node:test');const a=require('node:assert/strict');const S=require('../app/src/main/assets/google-snapshot.js');
const now=Date.now(),raw={source:'google',ok:true,temperature:20.1,humidity:66,plug:'off',checkedAtMs:now};
test('actual SDK snapshot reaches dashboard',()=>{let x=S.parse(JSON.stringify(raw),now);a.equal(x.temperature,20.1);a.equal(x.humidity,66);a.equal(x.plug,'off');a.equal(S.stale(x,now),false)});
test('missing reading never becomes zero',()=>{a.equal(S.parse({...raw,temperature:null},now).temperature,null);a.equal(S.parse({...raw,temperature:NaN},now).temperature,null);a.equal(S.parse({...raw,temperature:null,humidity:null,plug:'unknown'},now),null)});
test('stale and error state',()=>{a.equal(S.stale(S.parse(raw,now),now+600001),true);a.equal(S.stale(S.parse({...raw,error:'timeout'},now),now),true)});
test('history is checked-time based, deduplicated, excludes failures',()=>{let x=S.parse(raw,now),h=S.append([],x);a.equal(h.length,1);a.equal(S.append(h,x).length,1);a.equal(S.append(h,{...x,checkedAtMs:now+900000}).length,2);a.equal(S.append(h,{...x,error:'timeout',checkedAtMs:now+900000}).length,1)});

/* Pure reference policy for schedule analysis, not a device controller.
   Never invokes a bridge, network or plug. */
(function(root){
"use strict";
function evaluate(plan,s){
 const valid=Number.isFinite(s.temp)&&s.temp>=-40&&s.temp<=85&&s.online===true&&Number.isFinite(s.age)&&s.age>=0&&s.age<=10;
 const work=plan.days.includes(s.day)&&s.minute>=plan.start&&s.minute<plan.end;
 const mode=plan.mode||"automatic";
 const zone=mode==="protection"?"cold":work?"comfort":"cold";
 const low=zone==="comfort"?plan.target-.5:plan.minimum;
 const high=zone==="comfort"?plan.target+.2:plan.minimum+1;
 if(!valid||mode==="holiday")return {heat:false,zone,low,high,reason:!valid?"sensor fault":"holiday"};
 const heat=s.temp<low||(s.on===true&&s.temp<=high);
 return {heat,zone,low,high,reason:heat?"below threshold or hysteresis":"at target"};
}
function assessTransition(plan,before,after){
 const a=evaluate(plan,before),b=evaluate(plan,{...after,on:a.heat});
 return {before:a,after:b,requiresCheck:a.zone!==b.zone||a.heat!==b.heat};
}
const api={evaluate,assessTransition};if(typeof module!=="undefined")module.exports=api;else root.ScheduleReference=api;
})(globalThis);
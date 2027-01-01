package com.officeclimate;
import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.webkit.*;
import android.widget.*;
import android.text.InputType;
import org.json.JSONObject;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
public class MainActivity extends Activity {
 private WebView web;
 private HomeDashboardSync homeSync;
 @Override public void onCreate(Bundle b){
  super.onCreate(b);
  android.view.Window w=getWindow();
  android.widget.FrameLayout root=new android.widget.FrameLayout(this);
  root.setBackgroundColor(android.graphics.Color.rgb(18,23,34));
  web=new WebView(this);web.setBackgroundColor(android.graphics.Color.rgb(18,23,34));
  root.addView(web,new android.widget.FrameLayout.LayoutParams(-1,-1));
  if(android.os.Build.VERSION.SDK_INT>=30){
   w.setDecorFitsSystemWindows(false);
   w.setStatusBarColor(android.graphics.Color.TRANSPARENT);
   w.setNavigationBarColor(android.graphics.Color.TRANSPARENT);
   w.setNavigationBarContrastEnforced(false);
   root.setOnApplyWindowInsetsListener((v,i)->{
    android.graphics.Insets bars=i.getInsets(android.view.WindowInsets.Type.systemBars()|android.view.WindowInsets.Type.displayCutout());
    android.graphics.Insets ime=i.getInsets(android.view.WindowInsets.Type.ime());
    v.setPadding(bars.left,bars.top,bars.right,Math.max(bars.bottom,ime.bottom));
    return android.view.WindowInsets.CONSUMED;
   });
  }else{
   w.setStatusBarColor(0xff121722);w.setNavigationBarColor(0xff121722);
  }
  setContentView(root);root.requestApplyInsets();
  w.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
  WebSettings s=web.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setAllowFileAccessFromFileURLs(false);s.setAllowUniversalAccessFromFileURLs(false);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
  web.setWebViewClient(new WebViewClient(){@Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return true;}});
  web.addJavascriptInterface(new Bridge(),"AndroidClimate");
  homeSync=new HomeDashboardSync(this);ClimateWidget.refresh(this);
  web.loadUrl("file:///android_asset/index.html");
 }
 @Override protected void onResume(){super.onResume();if(homeSync!=null)homeSync.start();HomeBackground.INSTANCE.ensure(this);}
 @Override protected void onPause(){if(homeSync!=null)homeSync.stop();HomeDashboardStore.INSTANCE.restoreWidget(this);super.onPause();}
 @Override protected void onDestroy(){if(homeSync!=null)homeSync.destroy();if(web!=null){((android.view.ViewGroup)web.getParent()).removeView(web);web.destroy();web=null;}super.onDestroy();}
 class Bridge {
  @JavascriptInterface public String backgroundStatus(){return HomeBackground.INSTANCE.status(MainActivity.this);}
  @JavascriptInterface public void backgroundEnabled(boolean enabled){runOnUiThread(()->HomeBackground.INSTANCE.setAllowed(MainActivity.this,enabled));}
  @JavascriptInterface public String energyHistory(){return EnergyLedger.INSTANCE.history(MainActivity.this);}
  @JavascriptInterface public String googleHistory(){return HomeDashboardStore.INSTANCE.history(MainActivity.this);}
  @JavascriptInterface public void clearGoogleHistory(){HomeDashboardStore.INSTANCE.clearHistory(MainActivity.this);}
  @JavascriptInterface public String googleSnapshot(){return homeSync==null?"{}":homeSync.snapshot();}
  @JavascriptInterface public void refreshGoogle(){runOnUiThread(()->{if(homeSync!=null)homeSync.refreshNow();});}
  @JavascriptInterface public void snapshot(String value){if(value==null||value.length()>512)return;try{JSONObject data=new JSONObject(value);if(!"google".equals(data.optString("source"))&&!"test".equals(data.optString("source"))&&new JSONObject(homeSync==null?"{}":homeSync.snapshot()).optBoolean("ok"))return;android.content.SharedPreferences.Editor edit=getSharedPreferences("widget",0).edit();for(String key:new String[]{"value","status","target","mode","cost","source"}){String v=data.optString(key,"—");edit.putString(key,v.length()>30?v.substring(0,30):v);}edit.putLong("checked_at",data.optLong("checkedAtMs",0));edit.putLong("saved_at",System.currentTimeMillis()).apply();runOnUiThread(()->ClimateWidget.refresh(MainActivity.this));}catch(Exception ignored){}}
  @JavascriptInterface public void openSetupApp(String name){runOnUiThread(()->launchSetup(name));}
  @JavascriptInterface public String watchStatus(){return WatchNotifications.INSTANCE.status(MainActivity.this);}
  @JavascriptInterface public void watchUpdates(boolean enabled){runOnUiThread(()->{WatchNotifications.INSTANCE.setEnabled(MainActivity.this,enabled);if(enabled&&android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},9020);});}
  @JavascriptInterface public void sendWatchReading(){runOnUiThread(()->{if(android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},9020);Toast.makeText(MainActivity.this,"Allow notifications, then tap Send reading again.",Toast.LENGTH_LONG).show();return;}boolean queued=WatchNotifications.INSTANCE.requestRefresh(MainActivity.this);Toast.makeText(MainActivity.this,queued?"Read-only refresh requested":"Check connection and notification settings",Toast.LENGTH_SHORT).show();});}
  @JavascriptInterface public String protectionStatus(){return ClimateProtection.INSTANCE.status(MainActivity.this);}
  @JavascriptInterface public void setProtectionMinimum(double value){ClimateProtection.INSTANCE.setMinimum(MainActivity.this,value);}
  @JavascriptInterface public void protectionNotifications(){runOnUiThread(()->{if(android.os.Build.VERSION.SDK_INT>=33)requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},9017);else Toast.makeText(MainActivity.this,"Check notification settings if alerts are disabled.",Toast.LENGTH_LONG).show();});}
  @JavascriptInterface public void holidayRules(){runOnUiThread(()->new AlertDialog.Builder(MainActivity.this).setTitle("Start holiday?").setMessage("This pauses the Office Climate rules in Google Home and switches the Office Heater plug off. Routines you made in the Google Home app are not visible to this app and must be paused there. Monitoring continues.").setNegativeButton("Cancel",null).setPositiveButton("Start holiday",(d,w)->startActivity(new android.content.Intent(MainActivity.this,OfficeRoutineActivity.class).putExtra("holiday",true))).show());}
  @JavascriptInterface public String heaterStatus(){return ManualHeat.INSTANCE.status(MainActivity.this);}
  @JavascriptInterface public void heaterOff(){runOnUiThread(()->heater(0));}
  @JavascriptInterface public void heaterOn(int minutes){if(minutes!=30&&minutes!=60&&minutes!=120)return;String length=minutes==30?"30 minutes":minutes==60?"1 hour":"2 hours";runOnUiThread(()->{if(isFinishing()||isDestroyed())return;new AlertDialog.Builder(MainActivity.this).setTitle("Turn the heater on for "+length+"?").setMessage("Only do this if you are in the office, or someone there can check the heater. Make sure it is upright with nothing on or near it.\n\nGoogle Home will switch it off afterwards, even if your phone is off.").setNegativeButton("Cancel",(d,w)->callPage("onHeater","{\"cancelled\":true}")).setOnCancelListener(d->callPage("onHeater","{\"cancelled\":true}")).setPositiveButton("Turn on",(d,w)->heater(minutes)).show();});}
  @JavascriptInterface public void endHoliday(){runOnUiThread(()->new AlertDialog.Builder(MainActivity.this).setTitle("End holiday?").setMessage(OfficeRoutineActivityKt.RESUME_TEXT).setNegativeButton("Stay on holiday",null).setPositiveButton("Conditions met — resume",(d,w)->startActivity(new android.content.Intent(MainActivity.this,OfficeRoutineActivity.class).putExtra("resume",true))).show());}
  @JavascriptInterface public String outdoorStatus(){return OutdoorWeather.INSTANCE.status(MainActivity.this);}
  @JavascriptInterface public void searchPlace(String text){if(text==null||text.trim().length()<2)return;new Thread(()->callPage("onPlaces",OutdoorWeather.INSTANCE.search(text))).start();}
  @JavascriptInterface public void setPlace(String name,double lat,double lon){if(name==null||!OutdoorWeather.INSTANCE.setPlace(MainActivity.this,name,lat,lon))return;new Thread(()->{OutdoorWeather.INSTANCE.refresh(getApplicationContext());ClimateWidget.refresh(getApplicationContext());callPage("onOutdoor",OutdoorWeather.INSTANCE.status(getApplicationContext()));}).start();}
  @JavascriptInterface public void clearPlace(){OutdoorWeather.INSTANCE.clear(MainActivity.this);runOnUiThread(()->ClimateWidget.refresh(MainActivity.this));}
  @JavascriptInterface public void batterySettings(){runOnUiThread(()->{try{startActivity(new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+getPackageName())));}catch(android.content.ActivityNotFoundException e){Toast.makeText(MainActivity.this,"Open Android Settings → Apps → Office Climate → Battery",Toast.LENGTH_LONG).show();}});}
  @JavascriptInterface public void officeRoutines(String plan){if(plan==null||plan.length()>1024)return;runOnUiThread(()->startActivity(new android.content.Intent(MainActivity.this,OfficeRoutineActivity.class).putExtra("plan",plan)));}
  @JavascriptInterface public void nativeHome(){runOnUiThread(()->openNativeHome());}
  @JavascriptInterface public void signingInfo(){runOnUiThread(()->showSigningInfo());}
  @JavascriptInterface public void connect(){runOnUiThread(()->connectionDialog());}
 }
 private void callPage(String function,String json){runOnUiThread(()->{if(!isFinishing()&&!isDestroyed()&&web!=null)web.evaluateJavascript("window."+function+"("+json+")",null);});}
 private void heater(int minutes){ManualHeat.INSTANCE.request(this,minutes,json->{heaterDone(json);return kotlin.Unit.INSTANCE;});}
 private void heaterDone(String json){
  callPage("onHeater",json);
  try{if(new JSONObject(json).optBoolean("restart")&&!isFinishing()&&!isDestroyed())new AlertDialog.Builder(this).setTitle("Heater is off").setMessage("Your schedule can switch it back on today. Pause the schedule too? It stays paused until you end the holiday on the Schedule screen.").setNegativeButton("Leave schedule on",null).setPositiveButton("Pause schedule",(d,w)->startActivity(new android.content.Intent(this,OfficeRoutineActivity.class).putExtra("holiday",true))).show();}catch(org.json.JSONException ignored){}
 }
 private void openNativeHome(){
  String previous=HomeDiagnostics.previous(this);
  if(!previous.isEmpty()){
   new AlertDialog.Builder(this).setTitle("Previous Google Home error").setMessage(previous)
    .setNeutralButton("Copy report",(d,x)->{android.content.ClipboardManager cb=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);cb.setPrimaryClip(android.content.ClipData.newPlainText("Office Climate diagnostic",previous));})
    .setPositiveButton("Retry",(d,x)->{HomeDiagnostics.clear(this);launchNativeHome();}).setNegativeButton("Close",null).show();
  }else launchNativeHome();
 }
 private void launchNativeHome(){
  HomeDiagnostics.stage("Launch native activity");
  try{startActivity(new android.content.Intent(this,HomeConnectionActivity.class));}
  catch(Exception|LinkageError e){String report=HomeDiagnostics.record(this,"Launch native activity",e);HomeDiagnostics.clearStage();new AlertDialog.Builder(this).setTitle("Google Home could not open").setMessage(report).setPositiveButton("Close",null).show();}
 }
 private void showSigningInfo(){
  try {
   android.content.pm.PackageInfo info;
   android.content.pm.Signature[] signatures;
   if(android.os.Build.VERSION.SDK_INT>=28){info=getPackageManager().getPackageInfo(getPackageName(),android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);signatures=info.signingInfo.getApkContentsSigners();}
   else{info=getPackageManager().getPackageInfo(getPackageName(),android.content.pm.PackageManager.GET_SIGNATURES);signatures=info.signatures;}
   byte[] hash=java.security.MessageDigest.getInstance("SHA-1").digest(signatures[0].toByteArray());
   StringBuilder sb=new StringBuilder();for(byte b:hash){if(sb.length()>0)sb.append(":");sb.append(String.format(java.util.Locale.US,"%02X",b&255));}
   String value=sb.toString();new AlertDialog.Builder(this).setTitle("Installed app certificate").setMessage("Package: "+getPackageName()+"\nSHA-1: "+value+"\nDebug certificates can change between builds. Register a stable certificate before OAuth.").setPositiveButton("Copy SHA-1",(d,x)->{android.content.ClipboardManager cb=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);cb.setPrimaryClip(android.content.ClipData.newPlainText("App SHA-1",value));}).setNegativeButton("Close",null).show();
  }catch(Exception e){Toast.makeText(this,"Cannot read app signing certificate",Toast.LENGTH_LONG).show();}
 }
 private void launchSetup(String name){
  String pkg=null;String url=null;
  if("google".equals(name)){pkg="com.google.android.apps.chromecast.app";}
  else if("tapo".equals(name)){pkg="com.tplink.iot";}
  else if("smartlife".equals(name)){pkg="com.tuya.smartlife";}
  else if("sdk".equals(name)){url="https://developers.home.google.com/apis/android/sdk";}
  else if("oauth".equals(name)){url="https://developers.home.google.com/apis/android/oauth";}
  else if("automationHelp".equals(name)){url="https://support.google.com/googlehome/answer/15684394";}
  else return;
  try{
   if(pkg!=null){android.content.Intent launch=getPackageManager().getLaunchIntentForPackage(pkg);if(launch!=null){startActivity(launch);return;}url="https://play.google.com/store/apps/details?id="+pkg;}
   startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse(url)));
  }catch(android.content.ActivityNotFoundException e){Toast.makeText(this,"No app or browser available",Toast.LENGTH_LONG).show();}
 }
 private EditText field(LinearLayout l,String hint,boolean secret){EditText e=new EditText(this);e.setHint(hint);e.setSingleLine(true);if(secret)e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);l.addView(e);return e;}
 private ScrollView scroll(LinearLayout l){ScrollView s=new ScrollView(this);s.addView(l);return s;}
 private void connectionDialog(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);l.setPadding(24,0,24,0);EditText url=field(l,"https://your-home-assistant-host",false), token=field(l,"Home Assistant access token",true), temp=field(l,"sensor.office_temperature",false), humidity=field(l,"sensor.office_humidity (optional)",false), plug=field(l,"switch.office_heater",false);new AlertDialog.Builder(this).setTitle("Read-only device check").setMessage("HTTPS with a trusted certificate required. Token stays in memory for this check only. No commands are sent.").setView(scroll(l)).setNegativeButton("Cancel",null).setPositiveButton("Check",(d,w)->{String u=url.getText().toString().trim(),t=token.getText().toString().trim(),a=temp.getText().toString().trim(),h=humidity.getText().toString().trim(),p=plug.getText().toString().trim();new Thread(()->check(u,t,a,h,p)).start();}).show();}
 private JSONObject state(String base,String token,String entity) throws Exception {if(!entity.matches("[a-z_]+\\.[a-z0-9_]+"))throw new IOException("Invalid entity ID"); URL url=new URL(base+"/api/states/"+entity);HttpURLConnection c=(HttpURLConnection)url.openConnection();try{c.setInstanceFollowRedirects(false);c.setConnectTimeout(7000);c.setReadTimeout(7000);c.setRequestProperty("Authorization","Bearer "+token);c.setRequestProperty("Accept","application/json");if(c.getResponseCode()!=200)throw new IOException("Home Assistant returned HTTP "+c.getResponseCode());try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){out.write(b,0,n);if(out.size()>262144)throw new IOException("Response too large");}return new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8));}}finally{c.disconnect();}}
 private void check(String base,String token,String temp,String humidity,String plug){JSONObject r=new JSONObject();try{URI u=new URI(base);if(!"https".equals(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null||u.getQuery()!=null||u.getFragment()!=null||!(u.getPath().isEmpty()||u.getPath().equals("/"))||token.isEmpty())throw new IOException("Use a trusted HTTPS Home Assistant base URL and access token");base=base.replaceAll("/+$","");JSONObject t=state(base,token,temp),p=state(base,token,plug);r.put("temperature",t.getString("state"));r.put("unit",t.optJSONObject("attributes")==null?"":t.getJSONObject("attributes").optString("unit_of_measurement"));r.put("reported",t.optString("last_reported",t.optString("last_updated")));r.put("plug",p.getString("state"));if(!humidity.isEmpty())r.put("humidity",state(base,token,humidity).getString("state"));r.put("ok",true);}catch(Exception e){try{r.put("ok",false);r.put("error",e instanceof IOException?e.getMessage():"Connection or response invalid");}catch(Exception ignored){}}String json=r.toString();runOnUiThread(()->{if(!isFinishing()&&!isDestroyed()&&web!=null)web.evaluateJavascript("window.onDeviceCheck("+json+")",null);});}
}


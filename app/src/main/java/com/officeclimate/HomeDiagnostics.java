package com.officeclimate;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Pattern;

public final class HomeDiagnostics extends Application {
 private static volatile String stage;
 private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
 private static final Pattern BEARER = Pattern.compile("(?i)(bearer|token|access_token|id_token|refresh_token|password|secret)[\"'=: ]+[^\\s,;\"']+");
 private static final Pattern LONG_SECRET = Pattern.compile("[A-Za-z0-9_\\-]{32,}");
 private static SharedPreferences prefs(Context c){return c.getSharedPreferences("home_diagnostic",Context.MODE_PRIVATE);}
 public static void stage(String value){stage=value;}
 public static void clearStage(){stage=null;}

 /** Returns the stored report only if it was written by THIS build; older reports are discarded. */
 public static String previous(Context c){
  SharedPreferences p=prefs(c);
  String report=p.getString("last_failure","");
  if(report.isEmpty())return "";
  if(p.getInt("last_failure_version",-1)!=BuildConfig.VERSION_CODE||!BuildConfig.GIT_SHA.equals(p.getString("last_failure_sha",""))){clear(c);return "";}
  return report;
 }
 public static void clear(Context c){prefs(c).edit().remove("last_failure").remove("last_failure_version").remove("last_failure_sha").commit();}

 /** Removes e-mail addresses, credential-like key/value pairs and long opaque tokens. Method signatures are kept. */
 public static String sanitise(String s){
  if(s==null)return null;
  s=EMAIL.matcher(s).replaceAll("<email>");
  s=BEARER.matcher(s).replaceAll("$1=<redacted>");
  return LONG_SECRET.matcher(s).replaceAll("<redacted>");
 }

 static String environment(Context c){
  String gms="not installed";
  try{gms=c.getPackageManager().getPackageInfo("com.google.android.gms",0).versionName;}catch(Exception ignored){}
  SimpleDateFormat f=new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'",Locale.UK);f.setTimeZone(TimeZone.getTimeZone("UTC"));
  return "Report time: "+f.format(new Date())
   +"\nApp: "+BuildConfig.VERSION_NAME+" ("+BuildConfig.VERSION_CODE+") build "+BuildConfig.GIT_SHA
   +"\nAndroid: "+Build.VERSION.RELEASE+" (API "+Build.VERSION.SDK_INT+") "+Build.MANUFACTURER+" "+Build.MODEL
   +"\nGoogle Play services: "+gms
   +"\n"+SdkRuntimeProbe.summary();
 }

 public static String describe(Context c,String where,Throwable error){
  StringBuilder b=new StringBuilder("Office Climate diagnostic\n").append(environment(c)).append("\nStage: ").append(where);
  Throwable t=error;
  for(int cause=0;t!=null&&cause<6;cause++,t=t.getCause()){
   b.append(cause==0?"\n\n":"\nCaused by: ").append(t.getClass().getName());
   String msg=sanitise(t.getMessage());
   if(msg!=null)b.append(": ").append(msg);
   StackTraceElement[] frames=t.getStackTrace();
   for(int i=0;i<Math.min(frames.length,30);i++)b.append("\n  at ").append(frames[i].toString());
   if(frames.length>30)b.append("\n  … ").append(frames.length-30).append(" more");
   if(t.getCause()==t)break;
  }
  return b.toString();
 }
 public static String record(Context c,String where,Throwable error){
  String report=describe(c,where,error);
  prefs(c).edit().putString("last_failure",report).putInt("last_failure_version",BuildConfig.VERSION_CODE).putString("last_failure_sha",BuildConfig.GIT_SHA).commit();
  return report;
 }
 @Override public void onCreate(){super.onCreate();
  final Thread.UncaughtExceptionHandler previous=Thread.getDefaultUncaughtExceptionHandler();
  Thread.setDefaultUncaughtExceptionHandler((thread,error)->{
   try{String current=stage;if(current!=null)record(this,current+" [uncaught on thread "+thread.getName()+"]",error);}catch(Throwable ignored){}
   if(previous!=null)previous.uncaughtException(thread,error);
   else{android.os.Process.killProcess(android.os.Process.myPid());System.exit(10);}
  });
 }
}

package com.officeclimate;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

public final class HomeDiagnostics extends Application {
 private static volatile String stage;
 private static SharedPreferences prefs(Context c){return c.getSharedPreferences("home_diagnostic",Context.MODE_PRIVATE);}
 public static void stage(String value){stage=value;}
 public static void clearStage(){stage=null;}
 public static String previous(Context c){return prefs(c).getString("last_failure","");}
 public static void clear(Context c){prefs(c).edit().remove("last_failure").commit();}
 public static String describe(String where,Throwable error){
  StringBuilder b=new StringBuilder(where);Throwable t=error;
  for(int cause=0;t!=null&&cause<4;cause++,t=t.getCause()){
   b.append("\n").append(t.getClass().getName());
   StackTraceElement[] frames=t.getStackTrace();
   for(int i=0;i<Math.min(frames.length,8);i++)b.append("\n  at ").append(frames[i].toString());
   if(t.getCause()==t)break;
  }
  return b.toString();
 }
 public static String record(Context c,String where,Throwable error){
  String report=describe(where,error);prefs(c).edit().putString("last_failure",report).commit();return report;
 }
 @Override public void onCreate(){super.onCreate();
  final Thread.UncaughtExceptionHandler previous=Thread.getDefaultUncaughtExceptionHandler();
  Thread.setDefaultUncaughtExceptionHandler((thread,error)->{
   try{String current=stage;if(current!=null)record(this,current,error);}catch(Throwable ignored){}
   if(previous!=null)previous.uncaughtException(thread,error);
   else{android.os.Process.killProcess(android.os.Process.myPid());System.exit(10);}
  });
 }
}

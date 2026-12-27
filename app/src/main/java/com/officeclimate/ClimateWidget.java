package com.officeclimate;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.*;
import android.os.Bundle;
import android.widget.RemoteViews;
public class ClimateWidget extends AppWidgetProvider {
 static final String REFRESH="com.officeclimate.WIDGET_REFRESH";
 protected int layout(){return R.layout.widget;}
 @Override public void onReceive(Context c,Intent i){
  if(i!=null&&REFRESH.equals(i.getAction())){
   boolean queued=HomeBackground.INSTANCE.refreshSoon(c);
   android.widget.Toast.makeText(c,queued?"Refreshing office reading…":"Open Office Climate to connect or turn on background refresh",android.widget.Toast.LENGTH_SHORT).show();
   return;
  }
  super.onReceive(c,i);
 }
 private static String mode(Context c,String fallback){
  switch(c.getSharedPreferences("routine_cloud_v1",0).getString("cloudMode","unknown")){
   case "work": return "Schedule on";
   case "holiday": return "Holiday";
   case "partial": return "Holiday?";
   case "disabled": return "Paused";
   default: return fallback;
  }
 }
 public static void refresh(Context c){
  AppWidgetManager m=AppWidgetManager.getInstance(c);
  update(c,m,m.getAppWidgetIds(new ComponentName(c,ClimateWidget.class)),R.layout.widget);
  update(c,m,m.getAppWidgetIds(new ComponentName(c,WideWidget.class)),R.layout.widget_wide);
  update(c,m,m.getAppWidgetIds(new ComponentName(c,DashboardWidget.class)),R.layout.widget_dashboard);
 }
 static void update(Context c,AppWidgetManager m,int[] ids,int layout){
  android.content.SharedPreferences p=c.getSharedPreferences("widget",0);
  boolean ready=p.getLong("saved_at",0)>0; String source=p.getString("source","offline");
  for(int id:ids){
   RemoteViews v=new RemoteViews(c.getPackageName(),layout);
   v.setTextViewText(R.id.widget_value,ready?p.getString("value","—"):"—");
   long checked=p.getLong("checked_at",0);
   String googleDetail="Checked "+(checked>0?new java.text.SimpleDateFormat(android.text.format.DateUtils.isToday(checked)?"HH:mm":"d MMM HH:mm",java.util.Locale.UK).format(new java.util.Date(checked)):"unknown time");
   if(checked>0 && (System.currentTimeMillis()-checked>600000))googleDetail="Last seen "+googleDetail.substring(8);
   if("Refresh failed".equals(p.getString("status","")))googleDetail="Can't refresh. Last "+(checked>0?new java.text.SimpleDateFormat("HH:mm",java.util.Locale.UK).format(new java.util.Date(checked)):"—");
   v.setTextViewText(R.id.widget_detail,"google".equals(source)?googleDetail:ready?("test".equals(source)?"Test · ":"read".equals(source)?"Snapshot · ":"manual".equals(source)?"Manual · ":"")+p.getString("status","Not connected"):"Not connected");
   String outside="test".equals(source)?"":OutdoorWeather.INSTANCE.label(c);
   v.setTextViewText(R.id.widget_outside,outside);
   v.setViewVisibility(R.id.widget_outside,outside.isEmpty()?android.view.View.GONE:android.view.View.VISIBLE);
   v.setTextViewText(R.id.widget_target,ready?"Target "+p.getString("target","—"):"Target —");
   if(layout==R.layout.widget_dashboard){
    v.setTextViewText(R.id.widget_mode,ready?("google".equals(source)?mode(c,p.getString("mode","Off")):p.getString("mode","Off")):"Open app");
    v.setTextViewText(R.id.widget_cost,ready?"Est. "+p.getString("cost","—"):"Est. —");
   }
   PendingIntent open=PendingIntent.getActivity(c,0,new Intent(c,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
   v.setOnClickPendingIntent(R.id.widget_root,open);
   if(layout!=R.layout.widget_wide)v.setOnClickPendingIntent(R.id.widget_action,PendingIntent.getBroadcast(c,9018,new Intent(c,ClimateWidget.class).setAction(REFRESH),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT));
   m.updateAppWidget(id,v);
  }
 }
 @Override public void onUpdate(Context c,AppWidgetManager m,int[] ids){update(c,m,ids,layout());HomeBackground.INSTANCE.catchUp(c);}
 @Override public void onAppWidgetOptionsChanged(Context c,AppWidgetManager m,int id,Bundle options){update(c,m,new int[]{id},layout());}
}

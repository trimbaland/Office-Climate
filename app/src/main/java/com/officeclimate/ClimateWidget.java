package com.officeclimate;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.*;
import android.os.Bundle;
import android.widget.RemoteViews;
public class ClimateWidget extends AppWidgetProvider {
 protected int layout(){return R.layout.widget;}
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
   v.setTextViewText(R.id.widget_detail,ready?("test".equals(source)?"Test · ":"read".equals(source)?"Snapshot · ":"manual".equals(source)?"Manual · ":"")+p.getString("status","Not connected"):"Not connected");
   v.setTextViewText(R.id.widget_target,ready?"Plan "+p.getString("target","—"):"Target —");
   if(layout==R.layout.widget_dashboard){
    v.setTextViewText(R.id.widget_mode,ready?p.getString("mode","Off"):"Open app");
    v.setTextViewText(R.id.widget_cost,ready?"Est. "+p.getString("cost","—"):"Est. —");
   }
   PendingIntent open=PendingIntent.getActivity(c,0,new Intent(c,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
   v.setOnClickPendingIntent(R.id.widget_root,open);
   if(layout!=R.layout.widget_wide)v.setOnClickPendingIntent(R.id.widget_action,open);
   m.updateAppWidget(id,v);
  }
 }
 @Override public void onUpdate(Context c,AppWidgetManager m,int[] ids){update(c,m,ids,layout());}
 @Override public void onAppWidgetOptionsChanged(Context c,AppWidgetManager m,int id,Bundle options){update(c,m,new int[]{id},layout());}
}

package com.officeclimate;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;
public class ClimateWidget extends AppWidgetProvider {
 public static void refresh(Context c) { AppWidgetManager m=AppWidgetManager.getInstance(c); update(c,m,m.getAppWidgetIds(new ComponentName(c,ClimateWidget.class))); }
 static void update(Context c,AppWidgetManager m,int[] ids) { for(int id:ids){ RemoteViews v=new RemoteViews(c.getPackageName(),R.layout.widget); v.setTextViewText(R.id.widget_value,c.getSharedPreferences("widget",0).getString("value","Open app")); v.setTextViewText(R.id.widget_detail,"Last demo snapshot · tap to open"); v.setOnClickPendingIntent(R.id.widget_root,PendingIntent.getActivity(c,0,new Intent(c,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT)); m.updateAppWidget(id,v); } }
 @Override public void onUpdate(Context c,AppWidgetManager m,int[] ids){update(c,m,ids);}
}

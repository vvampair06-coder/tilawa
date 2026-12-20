package com.barbar.tilawa.widget
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.*
import androidx.glance.appwidget.*
import androidx.glance.layout.*
import androidx.glance.text.*
import androidx.glance.unit.ColorProvider
import com.barbar.tilawa.prayer.PrayerStore
class PrayerWidget:GlanceAppWidget(){
 override suspend fun provideGlance(ctx:Context,id:GlanceId){
  val (name,at)=PrayerStore.next(ctx)
  val mins=((at-System.currentTimeMillis())/60000).coerceAtLeast(0)
  provideContent{ Column(GlanceModifier.fillMaxSize().background(Color(0xFF171717)).padding(12.dp)){
   Text("الصلاة القادمة",style=TextStyle(color=ColorProvider(Color(0xFFF5E6B8)),fontSize=13.sp))
   Text(name,style=TextStyle(color=ColorProvider(Color.White),fontSize=24.sp,fontWeight=FontWeight.Bold))
   Text("بعد ${mins/60} ساعة و${mins%60} دقيقة",style=TextStyle(color=ColorProvider(Color(0xFFC9A227)),fontSize=14.sp)) } } }
}
class PrayerWidgetReceiver:GlanceAppWidgetReceiver(){ override val glanceAppWidget=PrayerWidget() }

package com.barbar.tilawa.prayer
import android.app.*
import android.content.*
import android.os.Build
import androidx.core.app.NotificationCompat
import com.barbar.tilawa.domain.*
import java.util.Calendar
object PrayerStore{
 fun save(ctx:Context,lat:Double,lng:Double,method:Int){ctx.getSharedPreferences("prayer",0).edit()
  .putFloat("lat",lat.toFloat()).putFloat("lng",lng.toFloat()).putInt("method",method).apply()}
 fun load(ctx:Context):Triple<Double,Double,Int>{val p=ctx.getSharedPreferences("prayer",0)
  return Triple(p.getFloat("lat",33.5731f).toDouble(),p.getFloat("lng",-7.5898f).toDouble(),p.getInt("method",0))}
 fun next(ctx:Context):Pair<String,Long>{ val (lat,lng,mi)=load(ctx); val cal=Calendar.getInstance()
  val tz=cal.timeZone.getOffset(cal.timeInMillis)/3600000.0
  for(add in 0..1){ val c=Calendar.getInstance().apply{add(Calendar.DAY_OF_YEAR,add)}
   val times=prayerTimes(lat,lng,tz,c.get(Calendar.YEAR),c.get(Calendar.MONTH)+1,c.get(Calendar.DAY_OF_MONTH),METHODS[mi])
   for((name,h) in times.list()){ if(name=="الشروق")continue
    val t=Calendar.getInstance().apply{add(Calendar.DAY_OF_YEAR,add);set(Calendar.HOUR_OF_DAY,h.toInt());set(Calendar.MINUTE,((h-h.toInt())*60).toInt());set(Calendar.SECOND,0)}
    if(t.timeInMillis>System.currentTimeMillis())return name to t.timeInMillis } }
  return "الفجر" to System.currentTimeMillis()+3600000 }
 fun scheduleAll(ctx:Context){ val (lat,lng,mi)=load(ctx); val cal=Calendar.getInstance()
  val tz=cal.timeZone.getOffset(cal.timeInMillis)/3600000.0
  val times=prayerTimes(lat,lng,tz,cal.get(Calendar.YEAR),cal.get(Calendar.MONTH)+1,cal.get(Calendar.DAY_OF_MONTH),METHODS[mi])
  val am=ctx.getSystemService(AlarmManager::class.java)
  times.list().forEachIndexed{idx,(name,h)-> if(name=="الشروق")return@forEachIndexed
   val t=Calendar.getInstance().apply{set(Calendar.HOUR_OF_DAY,h.toInt());set(Calendar.MINUTE,((h-h.toInt())*60).toInt());set(Calendar.SECOND,0)}
   if(t.timeInMillis<=System.currentTimeMillis())t.add(Calendar.DAY_OF_YEAR,1)
   val pi=PendingIntent.getBroadcast(ctx,100+idx,Intent(ctx,AlarmReceiver::class.java).putExtra("name",name),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
   try{ if(Build.VERSION.SDK_INT>=31&&!am.canScheduleExactAlarms())am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,t.timeInMillis,pi)
    else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,t.timeInMillis,pi) }catch(e:SecurityException){
    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,t.timeInMillis,pi) } } }
}
class AlarmReceiver:BroadcastReceiver(){ override fun onReceive(ctx:Context,intent:Intent){
 val name=intent.getStringExtra("name")?:"الصلاة"
 val prefs=ctx.getSharedPreferences("prayer",0); val mode=prefs.getString("adhan_$name","صوت")?:"صوت"
 val nm=ctx.getSystemService(NotificationManager::class.java)
 nm.createNotificationChannel(NotificationChannel("adhan","الأذان",NotificationManager.IMPORTANCE_HIGH))
 val b=NotificationCompat.Builder(ctx,"adhan").setSmallIcon(android.R.drawable.ic_dialog_info)
  .setContentTitle("حان وقت $name").setContentText("الصلاة خير من النوم").setAutoCancel(true)
 if(mode=="اهتزاز")b.setVibrate(longArrayOf(0,400,200,400))
 if(mode!="صامت")nm.notify(name.hashCode(),b.build())
 PrayerStore.scheduleAll(ctx) } }
class BootReceiver:BroadcastReceiver(){ override fun onReceive(ctx:Context,intent:Intent){PrayerStore.scheduleAll(ctx)} }

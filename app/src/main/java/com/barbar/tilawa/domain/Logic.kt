package com.barbar.tilawa.domain
import kotlin.math.*

object Arabic {
 fun normalize(s:String):String = s.replace(Regex("[\\u064B-\\u065F\\u0670\\u06D6-\\u06ED\\u0640]"),"")
  .replace(Regex("[إأآٱ]"),"ا").replace("ى","ي").replace("ة","ه").replace("ؤ","و").replace("ئ","ي")
  .replace(Regex("[^\\u0621-\\u064A\\s]")," ").replace(Regex("\\s+")," ").trim()
 fun words(s:String)=normalize(s).split(" ").filter{it.isNotBlank()}
 fun editDistance(a:String,b:String):Int{ val d=Array(a.length+1){IntArray(b.length+1)}
  for(i in 0..a.length)d[i][0]=i; for(j in 0..b.length)d[0][j]=j
  for(i in 1..a.length)for(j in 1..b.length)d[i][j]=minOf(d[i-1][j]+1,d[i][j-1]+1,d[i-1][j-1]+if(a[i-1]==b[j-1])0 else 1)
  return d[a.length][b.length] }
 fun similar(a:String,b:String)=a==b||(a.length>3&&editDistance(a,b)<=1)
}
enum class WordState{PENDING,CORRECT,ERROR,HESITANT}
data class AlignResult(val states:List<WordState>,val position:Int,val errors:List<Triple<Int,String,String>>)
/** Align heard words to expected starting at [start]; skip tolerance 4. */
fun align(expected:List<String>,heard:List<String>,start:Int):AlignResult{
 val states=MutableList(expected.size){if(it<start)WordState.CORRECT else WordState.PENDING}
 var pos=start; val errs=mutableListOf<Triple<Int,String,String>>()
 for(h in heard){
  var found=-1
  for(k in pos until min(expected.size,pos+5)) if(Arabic.similar(expected[k],h)){found=k;break}
  if(found>=0){ for(k in pos until found){states[k]=WordState.ERROR;errs.add(Triple(k,expected[k],"نسيان"))}
   states[found]=WordState.CORRECT; pos=found+1 }
  else if(pos<expected.size){ states[pos]=WordState.HESITANT; errs.add(Triple(pos,expected[pos],"نطق: سُمع «$h»")) }
 }
 return AlignResult(states,pos,errs)
}
data class PrayerMethod(val name:String,val fajr:Double,val isha:Double,val asrFactor:Int=1,val maghribMin:Int=0)
val METHODS=listOf(
 PrayerMethod("وزارة الأوقاف المغربية",19.0,17.0),
 PrayerMethod("رابطة العالم الإسلامي",18.0,17.0),
 PrayerMethod("أم القرى",18.5,0.0), PrayerMethod("المصرية",19.5,17.5),
 PrayerMethod("أمريكا الشمالية",15.0,15.0), PrayerMethod("كراتشي",18.0,18.0))
data class City(val name:String,val lat:Double,val lng:Double)
val CITIES=listOf(City("الدار البيضاء",33.5731,-7.5898),City("الرباط",34.0209,-6.8416),City("مراكش",31.6295,-7.9811),
 City("أكادير",30.4278,-9.5981),City("طنجة",35.7595,-5.8340),City("فاس",34.0181,-5.0078),City("وجدة",34.6814,-1.9086),
 City("العيون",27.1253,-13.1625),City("مكناس",33.8935,-5.5473),City("القنيطرة",34.2610,-6.5802),City("تطوان",35.5785,-5.3684),City("بني ملال",32.3373,-6.3498))
data class DayPrayers(val fajr:Double,val sunrise:Double,val dhuhr:Double,val asr:Double,val maghrib:Double,val isha:Double){
 fun list()=listOf("الفجر" to fajr,"الشروق" to sunrise,"الظهر" to dhuhr,"العصر" to asr,"المغرب" to maghrib,"العشاء" to isha) }
/** Offline solar prayer calculation. Times in local hours. */
fun prayerTimes(lat:Double,lng:Double,tzHours:Double,year:Int,month:Int,day:Int,m:PrayerMethod):DayPrayers{
 val n=dayOfYear(year,month,day).toDouble()
 val decl=-23.44*cos(Math.toRadians(360.0/365.0*(n+10)))
 val b=Math.toRadians(360.0/364.0*(n-81)); val eot=9.87*sin(2*b)-7.53*cos(b)-1.5*sin(b)
 val noon=12.0-tzHours-lng/15.0-eot/60.0
 fun hourAngle(angle:Double):Double{ val c=(sin(Math.toRadians(-angle))-sin(Math.toRadians(lat))*sin(Math.toRadians(decl)))/
   (cos(Math.toRadians(lat))*cos(Math.toRadians(decl))); return Math.toDegrees(acos(c.coerceIn(-1.0,1.0)))/15.0 }
 val sunrise=noon-hourAngle(0.833); val maghrib=noon+hourAngle(0.833)+m.maghribMin/60.0
 val fajr=noon-hourAngle(m.fajr)
 val isha=if(m.isha==0.0)maghrib+1.5 else noon+hourAngle(m.isha)
 val asrAlt=Math.toDegrees(atan(1.0/(m.asrFactor+tan(Math.toRadians(abs(lat-decl))))))
 val cAsr=(sin(Math.toRadians(asrAlt))-sin(Math.toRadians(lat))*sin(Math.toRadians(decl)))/(cos(Math.toRadians(lat))*cos(Math.toRadians(decl)))
 val asr=noon+Math.toDegrees(acos(cAsr.coerceIn(-1.0,1.0)))/15.0
 // Moroccan ministry rounding adjustments (approx): sunrise/dhuhr/maghrib rounded up to next minute handled by caller display
 return DayPrayers(fajr,sunrise,noon+0.02,asr,maghrib,isha)
}
fun dayOfYear(y:Int,m:Int,d:Int):Int{ val md=intArrayOf(31,if(y%4==0&&(y%100!=0||y%400==0))29 else 28,31,30,31,30,31,31,30,31,30,31)
 return md.take(m-1).sum()+d }
fun qiblaBearing(lat:Double,lng:Double):Double{
 val kaabaLat=Math.toRadians(21.4225); val kaabaLng=Math.toRadians(39.8262)
 val la=Math.toRadians(lat); val dLng=kaabaLng-Math.toRadians(lng)
 val y=sin(dLng); val x=cos(la)*tan(kaabaLat)-sin(la)*cos(dLng)
 return (Math.toDegrees(atan2(y,x))+360)%360 }
fun fmtTime(h:Double,arabicDigits:Boolean):String{ var t=h%24; if(t<0)t+=24
 val hh=t.toInt(); val mm=((t-hh)*60).toInt()
 var s="%02d:%02d".format(hh,mm)
 if(arabicDigits)s=s.map{ if(it.isDigit())"٠١٢٣٤٥٦٧٨٩"[it-'0'] else it }.joinToString("")
 return s }
fun sm2(ease:Double,interval:Int,reps:Int,quality:Int):Triple<Double,Int,Int>{
 if(quality<3)return Triple(max(1.3,ease-0.2),1,0)
 val ne=max(1.3,ease+(0.1-(5-quality)*(0.08+(5-quality)*0.02)))
 val ni=when(reps){0->1;1->6;else->(interval*ne).roundToInt()}
 return Triple(ne,ni,reps+1) }

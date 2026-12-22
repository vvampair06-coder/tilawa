package com.barbar.tilawa

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.*
import android.content.pm.PackageManager
import android.hardware.*
import android.icu.util.IslamicCalendar
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat
import com.barbar.tilawa.data.*
import com.barbar.tilawa.domain.*
import com.barbar.tilawa.prayer.*
import com.barbar.tilawa.speech.AndroidSpeechEngine
import com.barbar.tilawa.ui.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.*
import java.io.File
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*

fun todayKey()=SimpleDateFormat("yyyy-MM-dd",Locale.US).format(Date())
fun yesterdayKey():String{val c=Calendar.getInstance();c.add(Calendar.DAY_OF_YEAR,-1)
 return SimpleDateFormat("yyyy-MM-dd",Locale.US).format(c.time)}
fun dayKeyAgo(n:Int):String{val c=Calendar.getInstance();c.add(Calendar.DAY_OF_YEAR,-n)
 return SimpleDateFormat("yyyy-MM-dd",Locale.US).format(c.time)}
fun vibrate(ctx:Context,ms:Long=60){
 val v=ctx.getSystemService(Vibrator::class.java)
 if(Build.VERSION.SDK_INT>=26)v?.vibrate(VibrationEffect.createOneShot(ms,VibrationEffect.DEFAULT_AMPLITUDE))
 else @Suppress("DEPRECATION") v?.vibrate(ms) }

// ---------- Recitation correction ----------
@Composable fun ReciteScreen(cfg:Cfg,theme:ThemeDef,ayahs:List<Ayah>,surahs:List<SurahInfo>){
 val ctx=LocalContext.current
 var surah by remember{mutableStateOf(cfg.i("reciteSurah",1))}
 var ayahNum by remember{mutableStateOf(cfg.i("reciteAyah",1))}
 val ayah=ayahs.firstOrNull{it.surah==surah&&it.ayah==ayahNum}?:ayahs.first()
 val pageAyahs=remember(ayah.page){ayahs.filter{it.page==ayah.page}}
 val expected=remember(ayah){Arabic.words(ayah.text)}
 var states by remember{mutableStateOf<List<WordState>>(emptyList())}
 var trackedGlobal by remember{mutableStateOf(-1)}
 var running by remember{mutableStateOf(false)}
 val runningNow=rememberUpdatedState(running)
 var seconds by remember{mutableStateOf(0)}
 var msg by remember{mutableStateOf("")}
 var pos by remember{mutableStateOf(0)}
 var heardCount by remember{mutableStateOf(0)}
 val errCounts=remember{mutableMapOf<String,Int>()}
 // Whole-session totals across every ayah recited, for the stop summary.
 var sessionCorrect by remember{mutableStateOf(0)}
 var sessionErrors by remember{mutableStateOf(0)}
 var sessionAyahs by remember{mutableStateOf(0)}
 var goalDone by remember{mutableStateOf(false)}
 var streak by remember{mutableStateOf(0)}
 var bestStreak by remember{mutableStateOf(0)}
 var hint by remember{mutableStateOf("")}
 var lastProgress by remember{mutableStateOf(System.currentTimeMillis())}
 val countedCorrect=remember{mutableSetOf<String>()}
 val countedError=remember{mutableSetOf<String>()}
 val sessionMistakes=remember{mutableStateListOf<String>()}
 // Errors heard across ayahs in one utterance, flushed once on the final result.
 val pendingErrors=remember{mutableMapOf<String,RecError>()}
 // Speech callbacks outlive a composition: always read the latest ayah/listen.
 val posNow=rememberUpdatedState(pos)
 val ayahNow=rememberUpdatedState(ayah)
 val expectedNow=rememberUpdatedState(expected)
 val listenRef=remember{mutableStateOf<()->Unit>({})}
 val sensitivity=cfg.s("sensitivity","متوسطة")
 val threshold=when(sensitivity){"منخفضة"->0.4f;"عالية"->0.85f;else->0.6f}
 val engine=remember{AndroidSpeechEngine(ctx)}
 val perm=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
  if(!granted)msg="يلزم إذن الميكروفون" }
 LaunchedEffect(pos,ayah.global){lastProgress=System.currentTimeMillis();hint=""}
 LaunchedEffect(running){ while(running){delay(1000);seconds++
  // Tarteel-like help: after 8s of silence with no progress, hint the next word.
  if(cfg.b("silenceHint",true)&&System.currentTimeMillis()-lastProgress>8000)
   hint=expectedNow.value.getOrNull(posNow.value)?:"" } }
 val scroll=rememberScrollState()
 LaunchedEffect(ayah.global,pageAyahs.size){
  val idx=pageAyahs.indexOfFirst{it.global==ayah.global}.coerceAtLeast(0)
  if(pageAyahs.size>1&&scroll.maxValue in 1..1000000)scroll.animateScrollTo((scroll.maxValue*idx/(pageAyahs.size-1)).coerceIn(0,scroll.maxValue)) }
 // Reset only when the start ayah changes from outside; an internal advance
 // sets trackedGlobal first so mid-utterance progress in the next ayah is kept.
 LaunchedEffect(ayah.global){
  if(trackedGlobal!=ayah.global){trackedGlobal=ayah.global;pos=0
   states=List(expected.size){WordState.PENDING};errCounts.clear();heardCount=0} }
 lateinit var listen:()->Unit
 fun handle(heard:List<String>,conf:Float,final:Boolean){
  // Partial results are cumulative: only align the newly heard tail, never replay old words.
  val fresh=if(heard.size>=heardCount)heard.drop(heardCount) else heard
  heardCount=if(final)0 else heard.size
  // Word by word, so one utterance can cross ayah (and page) boundaries:
  // finishing an ayah moves straight to the next and keeps following.
  var cur=ayahNow.value; var curExpected=expectedNow.value; var curPos=pos
  var curStates=if(states.size==curExpected.size)states.toMutableList()
   else MutableList(curExpected.size){if(it<curPos)WordState.CORRECT else WordState.PENDING}
  for(raw in fresh){
   if(curPos>=curExpected.size){
    val next=ayahs.getOrNull(ayahs.indexOf(cur)+1)?:break
    sessionAyahs++;cur=next;curExpected=Arabic.words(cur.text);curPos=0
    curStates=MutableList(curExpected.size){WordState.PENDING} }
   val res=align(curExpected,listOf(Arabic.normalize(raw)),curPos)
   res.states.forEachIndexed{i,st->
    val key="${cur.global}:$i"
    if(st==WordState.CORRECT){if(curStates[i]!=WordState.ERROR)curStates[i]=WordState.CORRECT
     if(countedCorrect.add(key)&&key !in countedError){sessionCorrect++;streak++;if(streak>bestStreak)bestStreak=streak}}
    else if(st==WordState.ERROR||st==WordState.HESITANT){
     errCounts[key]=(errCounts[key]?:0)+1
     val isError=errCounts[key]!!>=2||conf<threshold
     curStates[i]=if(isError)WordState.ERROR else WordState.HESITANT
     if(isError&&countedError.add(key)){sessionErrors++;streak=0
      if(countedCorrect.remove(key))sessionCorrect--
      sessionMistakes.add("${cur.surah}:${cur.ayah} ${curExpected.getOrNull(i)?:""}")
      if(cfg.b("vibrateOnError",true))vibrate(ctx,120)} } }
   res.errors.forEach{(idx,word,type)->
    val key="${cur.global}:$idx"
    if((errCounts[key]?:0)>=2||conf<threshold)
     pendingErrors[key]=RecError(surah=cur.surah,ayah=cur.ayah,word=word,type=type) }
   curPos=res.position }
  if(curPos>=curExpected.size){
   val next=ayahs.getOrNull(ayahs.indexOf(cur)+1)
   if(next!=null){sessionAyahs++;cur=next;curExpected=Arabic.words(cur.text);curPos=0
    curStates=MutableList(curExpected.size){WordState.PENDING}} }
  states=curStates;pos=curPos
  val goal=cfg.i("reciteGoal",10)
  if(goal>0&&sessionAyahs>=goal&&!goalDone){goalDone=true;msg="أحسنت! وصلت لهدف الجلسة: $goal آيات";vibrate(ctx,200)}
  if(cur.global!=ayahNow.value.global){trackedGlobal=cur.global;surah=cur.surah;ayahNum=cur.ayah
   saveI("reciteSurah",cur.surah);saveI("reciteAyah",cur.ayah);vibrate(ctx,40)}
  if(final){
   val toSave=pendingErrors.values.toList();pendingErrors.clear()
   scope.launch{ toSave.forEach{DAO.addError(it)}
    val st=DAO.stat(todayKey())?:DayStat(todayKey())
    DAO.upsertStat(st.copy(words=st.words+fresh.size,minutes=st.minutes+seconds/60)) }
   if(runningNow.value)scope.launch{delay(250);if(runningNow.value)listenRef.value()}
  }
 }
 listen={
  engine.start({h,c->handle(h,c,false)},{h,c->handle(h,c,true)},
   {e-> if(runningNow.value&&e=="RESTART")scope.launch{delay(300);if(runningNow.value)listenRef.value()}
        else{msg=e;running=false} }) }
 listenRef.value=listen
 DisposableEffect(Unit){onDispose{engine.stop()}}
 // While reciting, keep the mushaf page awake so the screen never sleeps mid-ayah.
 DisposableEffect(running){
  val window=(ctx as? Activity)?.window
  if(running)window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
  onDispose{window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)} }
 Column(Modifier.fillMaxSize().background(theme.bg).padding(horizontal=14.dp,vertical=8.dp)){
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
   Text("${surahs.getOrNull(surah-1)?.name?:""} • ${ayah.ayah}",color=Gold,fontSize=15.sp,fontWeight=FontWeight.Bold)
   Text("صفحة ${ayah.page}",color=theme.text.copy(alpha=0.7f),fontSize=13.sp)
   Text("%02d:%02d".format(seconds/60,seconds%60),color=theme.text.copy(alpha=0.7f),fontSize=13.sp) }
  if(running&&(sessionCorrect+sessionErrors)>0)
   Text("صحيحة: $sessionCorrect • أخطاء: $sessionErrors • الدقة: ${sessionCorrect*100/(sessionCorrect+sessionErrors)}% • سلسلة صحيحة: $streak",
    color=theme.text.copy(alpha=0.7f),fontSize=13.sp,modifier=Modifier.padding(top=4.dp))
  if(running&&cfg.i("reciteGoal",10)>0)
   Text("آيات الجلسة: $sessionAyahs / الهدف ${cfg.i("reciteGoal",10)}",color=theme.text.copy(alpha=0.7f),fontSize=13.sp,modifier=Modifier.padding(top=4.dp))
  if(msg.isNotBlank())Text(msg,color=Color(0xFFFF9800),fontSize=13.sp,modifier=Modifier.padding(top=4.dp))
  if(running&&hint.isNotBlank())Text("تلميح: $hint",color=Gold,fontSize=15.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=4.dp))
  if(!running&&msg.isBlank()&&cfg.s("lastSession","").isNotBlank())
   Text(cfg.s("lastSession",""),color=theme.text.copy(alpha=0.7f),fontSize=13.sp,modifier=Modifier.padding(top=4.dp))
  if(!running&&cfg.s("sessionHistory","").isNotBlank())
   Text("آخر الجلسات:\n"+cfg.s("sessionHistory",""),color=theme.text.copy(alpha=0.7f),fontSize=13.sp,modifier=Modifier.padding(top=4.dp))
  if(!running&&(cfg.i("reciteDayStreak",0)>0||cfg.i("dailyReciteGoal",20)>0)){
   val todayAyahs=if(cfg.s("lastReciteDay","")==todayKey())cfg.i("todayReciteAyahs",0) else 0
   val dailyGoal=cfg.i("dailyReciteGoal",20)
   val goalPart=if(dailyGoal<=0)"" else if(todayAyahs>=dailyGoal)" • هدف اليوم تحقق ✓" else " • هدف اليوم: $todayAyahs/$dailyGoal (باقي ${dailyGoal-todayAyahs})"
   val bestDayStreak=if(cfg.i("bestDayStreak",0)>cfg.i("reciteDayStreak",0))" • أطول سلسلة: ${cfg.i("bestDayStreak",0)} يوم" else ""
   val totalDays=if(cfg.i("totalReciteDays",0)>0)" • أيام التسميع: ${cfg.i("totalReciteDays",0)}" else ""
   val avgDay=if(cfg.i("totalReciteDays",0)>0&&cfg.i("totalReciteAyahs",0)>0)
    " • متوسط اليوم: ${cfg.i("totalReciteAyahs",0)/cfg.i("totalReciteDays",1)} آية" else ""
   Text("اليوم: $todayAyahs آية • سلسلة أيام التسميع: ${cfg.i("reciteDayStreak",0)}$bestDayStreak$totalDays$avgDay$goalPart",
    color=theme.text.copy(alpha=0.7f),fontSize=13.sp,modifier=Modifier.padding(top=4.dp)) }
  if(!running&&(cfg.s("reciteWeek","").isNotBlank()||cfg.i("weeklyReciteGoal",100)>0)){
   // Ayahs recited over the last 7 days (today included), from the saved day map.
   val since=dayKeyAgo(6)
   val weekAyahs=cfg.s("reciteWeek","").split(",").mapNotNull{part->
    val kv=part.split(":"); if(kv.size==2&&kv[0]>=since)kv[1].toIntOrNull() else null}.sum()
   val weeklyGoal=cfg.i("weeklyReciteGoal",100)
   val weekGoalPart=if(weeklyGoal<=0)"" else if(weekAyahs>=weeklyGoal)" • هدف الأسبوع تحقق ✓"
    else " • هدف الأسبوع: $weekAyahs/$weeklyGoal (باقي ${weeklyGoal-weekAyahs})"
   if(weekAyahs>0||weeklyGoal>0)Text("آخر ٧ أيام: $weekAyahs آية$weekGoalPart",
    color=theme.text.copy(alpha=0.7f),fontSize=13.sp,modifier=Modifier.padding(top=4.dp)) }
  if(!running&&cfg.i("totalReciteSessions",0)>0){
   val totC=cfg.i("totalCorrectWords",0); val totE=cfg.i("totalErrorWords",0)
   val overall=if(totC+totE>0)" • الدقة العامة: ${totC*100/(totC+totE)}% (صحيحة: $totC • أخطاء: $totE)" else ""
   val totSec=cfg.i("totalReciteSeconds",0)
   val totMin=if(totSec>0)totSec/60 else cfg.i("totalReciteMinutes",0)
   val bestSess=if(cfg.i("bestSessionAyahs",0)>0)" • أطول جلسة: ${cfg.i("bestSessionAyahs",0)} آية" else ""
   val bestDay=if(cfg.i("bestDayAyahs",0)>0)" • أحسن يوم: ${cfg.i("bestDayAyahs",0)} آية" else ""
   val sess=cfg.i("totalReciteSessions",0)
   val avgPart=if(sess>0)" • متوسط الجلسة: ${cfg.i("totalReciteAyahs",0)/sess} آية" else ""
   val bestPace=if(cfg.i("bestPaceEver",0)>0)" • أحسن سرعة: ${cfg.i("bestPaceEver",0)} كلمة/دقيقة" else ""
   val avgDurSec=if(sess>0)totSec/sess else 0
   val avgDur=if(avgDurSec>0)" • متوسط مدة الجلسة: ${avgDurSec/60}:${(avgDurSec%60).toString().padStart(2,'0')}" else ""
   val errRate=if(totC+totE>0)" • أخطاء لكل ١٠٠ كلمة: ${totE*100/(totC+totE)}" else ""
   val avgPace=if(totSec>=60&&totC>0)" • متوسط السرعة: ${totC*60/totSec} كلمة/دقيقة" else ""
   val bestDurSec=cfg.i("bestSessionSeconds",0)
   val bestDur=if(bestDurSec>0)" • أطول جلسة وقتاً: ${bestDurSec/60}:${(bestDurSec%60).toString().padStart(2,'0')}" else ""
   val totWords=if(totC+totE>0)" • مجموع الكلمات: ${totC+totE}" else ""
   val avgWords=if(sess>0&&totC+totE>0)" • متوسط كلمات الجلسة: ${(totC+totE)/sess}" else ""
   val avgErr=if(sess>0&&totE>0)" • متوسط أخطاء الجلسة: ${totE/sess}" else ""
   val avgCorrect=if(sess>0&&totC>0)" • متوسط صحيحة الجلسة: ${totC/sess}" else ""
   val avgDayMin=if(cfg.i("totalReciteDays",0)>0&&totMin>0)" • متوسط دقائق اليوم: ${totMin/cfg.i("totalReciteDays",1)}" else ""
   val avgDayCorrect=if(cfg.i("totalReciteDays",0)>0&&totC>0)" • متوسط صحيحة اليوم: ${totC/cfg.i("totalReciteDays",1)}" else ""
   val avgDaySess=if(cfg.i("totalReciteDays",0)>0&&sess>0)" • متوسط جلسات اليوم: ${sess*10/cfg.i("totalReciteDays",1)/10}.${sess*10/cfg.i("totalReciteDays",1)%10}" else ""
   val avgDayErr=if(cfg.i("totalReciteDays",0)>0&&totE>0)" • متوسط أخطاء اليوم: ${totE/cfg.i("totalReciteDays",1)}" else ""
   val avgDayWords=if(cfg.i("totalReciteDays",0)>0&&totC+totE>0)" • متوسط كلمات اليوم: ${(totC+totE)/cfg.i("totalReciteDays",1)}" else ""
   val totHours=if(totSec>=3600)" • وقت التسميع الكلي: ${totSec/3600}:${((totSec%3600)/60).toString().padStart(2,'0')} ساعة" else ""
   val ayahPerMin=if(totSec>=60&&cfg.i("totalReciteAyahs",0)>0)" • آيات لكل دقيقة: ${cfg.i("totalReciteAyahs",0)*600/totSec/10}.${cfg.i("totalReciteAyahs",0)*600/totSec%10}" else ""
   val secPerAyah=if(totSec>0&&cfg.i("totalReciteAyahs",0)>0)" • ثواني لكل آية: ${totSec/cfg.i("totalReciteAyahs",1)}" else ""
   val mushafPct=if(cfg.i("totalReciteAyahs",0)>0)" • ما يعادل من المصحف: ${cfg.i("totalReciteAyahs",0)*1000/6236/10}.${cfg.i("totalReciteAyahs",0)*1000/6236%10}%" else ""
   val juzEquiv=if(cfg.i("totalReciteAyahs",0)>0)" • ما يعادل من الأجزاء: ${cfg.i("totalReciteAyahs",0)*300/6236/10}.${cfg.i("totalReciteAyahs",0)*300/6236%10} جزء" else ""
   val pageEquiv=if(cfg.i("totalReciteAyahs",0)>0)" • ما يعادل من الصفحات: ${cfg.i("totalReciteAyahs",0)*6040/6236/10}.${cfg.i("totalReciteAyahs",0)*6040/6236%10} صفحة" else ""
   val hizbEquiv=if(cfg.i("totalReciteAyahs",0)>0)" • ما يعادل من الأحزاب: ${cfg.i("totalReciteAyahs",0)*600/6236/10}.${cfg.i("totalReciteAyahs",0)*600/6236%10} حزب" else ""
   val rubEquiv=if(cfg.i("totalReciteAyahs",0)>0)" • ما يعادل من أرباع الأحزاب: ${cfg.i("totalReciteAyahs",0)*2400/6236/10}.${cfg.i("totalReciteAyahs",0)*2400/6236%10} ربع" else ""
   val surahEquiv=if(cfg.i("totalReciteAyahs",0)>0)" • ما يعادل من السور: ${cfg.i("totalReciteAyahs",0)*1140/6236/10}.${cfg.i("totalReciteAyahs",0)*1140/6236%10} سورة" else ""
   val khatmaLeft=when{cfg.i("totalReciteAyahs",0)>=6236->" • ختمات كاملة: ${cfg.i("totalReciteAyahs",0)/6236}";cfg.i("totalReciteAyahs",0)>0->" • باقي لختمة كاملة: ${6236-cfg.i("totalReciteAyahs",0)} آية";else->""}
   val khatmaDays=if(cfg.i("totalReciteAyahs",0)>0&&cfg.i("totalReciteDays",0)>0)
    " • بهذا المعدل تختم بعد: ${((6236-cfg.i("totalReciteAyahs",0)%6236)*cfg.i("totalReciteDays",0)+cfg.i("totalReciteAyahs",0)-1)/cfg.i("totalReciteAyahs",1)} يوم" else ""
   val khatmaSessions=if(cfg.i("totalReciteAyahs",0)>0&&sess>0)
    " • أو بعد: ${((6236-cfg.i("totalReciteAyahs",0)%6236)*sess+cfg.i("totalReciteAyahs",0)-1)/cfg.i("totalReciteAyahs",1)} جلسة" else ""
   val khatmaMinutes=if(cfg.i("totalReciteAyahs",0)>0&&totSec>0)
    " • أو بعد: ${(((6236-cfg.i("totalReciteAyahs",0)%6236).toLong()*totSec+cfg.i("totalReciteAyahs",0).toLong()*60-1)/(cfg.i("totalReciteAyahs",1).toLong()*60))} دقيقة تسميع" else ""
   val khatmaHours=if(cfg.i("totalReciteAyahs",0)>0&&totSec>0&&(6236-cfg.i("totalReciteAyahs",0)%6236).toLong()*totSec*10>=cfg.i("totalReciteAyahs",1).toLong()*3600)
    " • أو بعد: ${((6236-cfg.i("totalReciteAyahs",0)%6236).toLong()*totSec*10/(cfg.i("totalReciteAyahs",1).toLong()*3600))/10}.${((6236-cfg.i("totalReciteAyahs",0)%6236).toLong()*totSec*10/(cfg.i("totalReciteAyahs",1).toLong()*3600))%10} ساعة تسميع" else ""
   val khatmaWeeks=if(cfg.i("totalReciteAyahs",0)>0&&cfg.i("totalReciteDays",0)>0){
    val daysEst=((6236-cfg.i("totalReciteAyahs",0)%6236).toLong()*cfg.i("totalReciteDays",0)+cfg.i("totalReciteAyahs",0)-1)/cfg.i("totalReciteAyahs",1)
    " • أو بعد: ${(daysEst+6)/7} أسبوع"} else ""
   val khatmaMonths=if(cfg.i("totalReciteAyahs",0)>0&&cfg.i("totalReciteDays",0)>0){
    val daysEst=((6236-cfg.i("totalReciteAyahs",0)%6236).toLong()*cfg.i("totalReciteDays",0)+cfg.i("totalReciteAyahs",0)-1)/cfg.i("totalReciteAyahs",1)
    " • أو بعد: ${(daysEst+29)/30} شهر"} else ""
   val khatmaPagesLeft=if(cfg.i("totalReciteAyahs",0)>0)
    " • باقي لختمة: ${(((6236-cfg.i("totalReciteAyahs",0)%6236).toLong()*604+6235)/6236)} صفحة تقريباً" else ""
   val khatmaJuzLeft=if(cfg.i("totalReciteAyahs",0)>0)
    " • باقي لختمة: ${(((6236-cfg.i("totalReciteAyahs",0)%6236).toLong()*30+6235)/6236)} جزء تقريباً" else ""
   val khatmaHizbLeft=if(cfg.i("totalReciteAyahs",0)>0)
    " • باقي لختمة: ${(((6236-cfg.i("totalReciteAyahs",0)%6236).toLong()*60+6235)/6236)} حزب تقريباً" else ""
   val khatmaRubLeft=if(cfg.i("totalReciteAyahs",0)>0)
    " • باقي لختمة: ${(((6236-cfg.i("totalReciteAyahs",0)%6236).toLong()*240+6235)/6236)} ربع حزب تقريباً" else ""
   val khatmaSurahLeft=if(cfg.i("totalReciteAyahs",0)>0)
    " • باقي لختمة: ${(((6236-cfg.i("totalReciteAyahs",0)%6236).toLong()*114+6235)/6236)} سورة تقريباً" else ""
   val khatmaPctLeft=if(cfg.i("totalReciteAyahs",0)>0)
    " • باقي لختمة: ${(6236-cfg.i("totalReciteAyahs",0)%6236)*1000/6236/10}.${(6236-cfg.i("totalReciteAyahs",0)%6236)*1000/6236%10}%" else ""
   val khatmaWordsLeft=if(cfg.i("totalReciteAyahs",0)>0&&totC+totE>0)
    " • باقي لختمة: ${((6236-cfg.i("totalReciteAyahs",0)%6236).toLong()*(totC+totE)+cfg.i("totalReciteAyahs",0)-1)/cfg.i("totalReciteAyahs",1)} كلمة تقريباً" else ""
   val khatmaCorrectLeft=if(cfg.i("totalReciteAyahs",0)>0&&totC>0)
    " • منها صحيحة تقريباً: ${((6236-cfg.i("totalReciteAyahs",0)%6236).toLong()*totC+cfg.i("totalReciteAyahs",0)-1)/cfg.i("totalReciteAyahs",1)} كلمة" else ""
   val khatmaErrorLeft=if(cfg.i("totalReciteAyahs",0)>0&&totE>0)
    " • ومنها أخطاء تقريباً: ${((6236-cfg.i("totalReciteAyahs",0)%6236).toLong()*totE+cfg.i("totalReciteAyahs",0)-1)/cfg.i("totalReciteAyahs",1)} كلمة" else ""
   val khatmaAccuracy=if(totC+totE>0)
    " • الدقة المتوقعة لباقي الختمة: ${totC.toLong()*1000/(totC+totE)/10}.${totC.toLong()*1000/(totC+totE)%10}%" else ""
   val khatmaErrorPct=if(totC+totE>0)
    " • نسبة الأخطاء المتوقعة لباقي الختمة: ${totE.toLong()*1000/(totC+totE)/10}.${totE.toLong()*1000/(totC+totE)%10}%" else ""
   val khatmaErrPerPage=if(cfg.i("totalReciteAyahs",0)>0&&totE>0)
    " • أخطاء متوقعة لكل صفحة باقية: ${totE.toLong()*62360/(cfg.i("totalReciteAyahs",1).toLong()*604)/10}.${totE.toLong()*62360/(cfg.i("totalReciteAyahs",1).toLong()*604)%10}" else ""
   val khatmaCorrectPerPage=if(cfg.i("totalReciteAyahs",0)>0&&totC>0)
    " • صحيحة متوقعة لكل صفحة باقية: ${totC.toLong()*62360/(cfg.i("totalReciteAyahs",1).toLong()*604)/10}.${totC.toLong()*62360/(cfg.i("totalReciteAyahs",1).toLong()*604)%10}" else ""
   Text("المجموع: ${cfg.i("totalReciteAyahs",0)} آية • جلسات: $sess$avgPart • أفضل دقة: ${cfg.i("bestAccuracy",0)}%$overall • دقائق التسميع: $totMin • أفضل سلسلة: ${cfg.i("bestStreakEver",0)}$bestSess$bestDay$bestPace$avgPace$avgDur$bestDur$errRate$totWords$avgWords$avgErr$avgCorrect$avgDayMin$avgDayCorrect$avgDaySess$avgDayErr$avgDayWords$totHours$ayahPerMin$secPerAyah$mushafPct$juzEquiv$pageEquiv$hizbEquiv$rubEquiv$surahEquiv$khatmaLeft$khatmaDays$khatmaSessions$khatmaMinutes$khatmaHours$khatmaWeeks$khatmaMonths$khatmaPagesLeft$khatmaJuzLeft$khatmaHizbLeft$khatmaRubLeft$khatmaSurahLeft$khatmaPctLeft$khatmaWordsLeft$khatmaCorrectLeft$khatmaErrorLeft$khatmaAccuracy$khatmaErrorPct$khatmaErrPerPage$khatmaCorrectPerPage",
    color=theme.text.copy(alpha=0.7f),fontSize=13.sp,modifier=Modifier.padding(top=4.dp)) }
  if(!running&&sessionMistakes.isNotEmpty())
   Text("أخطاء الجلسة: "+sessionMistakes.joinToString(" • "),color=Color(0xFFFF9800),fontSize=13.sp,modifier=Modifier.padding(top=4.dp))
  if(!running&&cfg.s("mistakeCounts","").isNotBlank()){
   // Most repeated mistakes across sessions, for focused review.
   val top=cfg.s("mistakeCounts","").split("\n").mapNotNull{line->
    val kv=line.split("\t"); if(kv.size==2)kv[1] to (kv[0].toIntOrNull()?:0) else null}
    .sortedByDescending{it.second}.take(5)
   if(top.isNotEmpty())Text("أكثر الأخطاء تكراراً: "+top.joinToString(" • "){"${it.first} ×${it.second}"},
    color=Color(0xFFFF9800),fontSize=13.sp,modifier=Modifier.padding(top=4.dp)) }
  Box(Modifier.weight(1f).verticalScroll(scroll)){
   AyahFlow(pageAyahs,if(cfg.s("riwaya","warsh")=="warsh")warshFont else hafsFont,
    cfg.f("fontSize",27f).coerceIn(22f,34f),-1,theme,true,
    onLong={},wordStates=mapOf(ayah.global to states),flowing=true,
    currentAyah=ayah.global,currentWord=pos.coerceIn(0,(expected.size-1).coerceAtLeast(0)),hideUpcoming=cfg.b("hideUpcoming",false)) }
  Box(Modifier.fillMaxWidth().padding(vertical=10.dp),contentAlignment=Alignment.Center){
   Button(onClick={
     if(running){running=false;engine.stop()
      val total=sessionCorrect+sessionErrors
      val pace=if(seconds>0)sessionCorrect*60/seconds else 0
      val accuracy=if(total>0)sessionCorrect*100/total else 0
      // Accuracy trend versus the previous non-empty session.
      val prevAccuracy=cfg.i("prevAccuracy",-1)
      val trend=if(total==0||prevAccuracy<0)"" else if(accuracy>prevAccuracy)" • الدقة تحسنت +${accuracy-prevAccuracy}%"
       else if(accuracy<prevAccuracy)" • الدقة نقصت ${prevAccuracy-accuracy}%" else " • الدقة ثابتة"
      val summary="آيات: $sessionAyahs • كلمات صحيحة: $sessionCorrect • أخطاء: $sessionErrors • الدقة: $accuracy%$trend • أفضل سلسلة: $bestStreak • السرعة: $pace كلمة/دقيقة • الوقت: %02d:%02d".format(seconds/60,seconds%60)
      msg="انتهت الجلسة • $summary";save("lastSession","آخر جلسة • $summary")
      // Cumulative recitation record across sessions (empty sessions do not count).
      if(total>0){saveI("totalReciteAyahs",cfg.i("totalReciteAyahs",0)+sessionAyahs)
       saveI("totalReciteSessions",cfg.i("totalReciteSessions",0)+1)
       if(accuracy>cfg.i("bestAccuracy",0))saveI("bestAccuracy",accuracy)
       if(bestStreak>cfg.i("bestStreakEver",0))saveI("bestStreakEver",bestStreak)
       // Best recitation pace record (correct words per minute).
       if(pace>cfg.i("bestPaceEver",0))saveI("bestPaceEver",pace)
       // Exact seconds so short sessions are not lost to minute truncation;
       // migrate old minute-only totals once (minutes*60) on first save.
       val prevSec=if(cfg.i("totalReciteSeconds",0)>0)cfg.i("totalReciteSeconds",0) else cfg.i("totalReciteMinutes",0)*60
       val newSec=prevSec+seconds
       saveI("totalReciteSeconds",newSec)
       saveI("totalReciteMinutes",newSec/60)
       if(sessionAyahs>cfg.i("bestSessionAyahs",0))saveI("bestSessionAyahs",sessionAyahs)
       // Longest single session by time.
       if(seconds>cfg.i("bestSessionSeconds",0))saveI("bestSessionSeconds",seconds)
       saveI("totalCorrectWords",cfg.i("totalCorrectWords",0)+sessionCorrect)
       saveI("totalErrorWords",cfg.i("totalErrorWords",0)+sessionErrors)
       saveI("prevAccuracy",accuracy)
       // Daily recitation streak + today's ayahs (empty sessions do not count).
       val today=todayKey(); val lastDay=cfg.s("lastReciteDay","")
       val todayTotal=if(lastDay!=today)sessionAyahs else cfg.i("todayReciteAyahs",0)+sessionAyahs
       val newDayStreak=if(lastDay==today)cfg.i("reciteDayStreak",0)
        else if(lastDay==yesterdayKey())cfg.i("reciteDayStreak",0)+1 else 1
       if(lastDay!=today){saveI("reciteDayStreak",newDayStreak)
        save("lastReciteDay",today)
        // Total distinct recitation days across all sessions.
        saveI("totalReciteDays",cfg.i("totalReciteDays",0)+1)}
       // Longest day-streak record, kept even after a gap resets the current streak.
       if(newDayStreak>cfg.i("bestDayStreak",0))saveI("bestDayStreak",newDayStreak)
       saveI("todayReciteAyahs",todayTotal)
       // Best single day record (most ayahs recited in one day).
       if(todayTotal>cfg.i("bestDayAyahs",0))saveI("bestDayAyahs",todayTotal)
       // Last-7-days ayahs map "yyyy-MM-dd:n,...", pruned to the week window.
       val since=dayKeyAgo(6)
       val week=mutableMapOf<String,Int>()
       cfg.s("reciteWeek","").split(",").forEach{part->
        val kv=part.split(":")
        if(kv.size==2&&kv[0]>=since)week[kv[0]]=kv[1].toIntOrNull()?:0 }
       week[today]=(week[today]?:0)+sessionAyahs
       save("reciteWeek",week.entries.sortedBy{it.key}.joinToString(","){"${it.key}:${it.value}"})
       // Last-5 sessions history (newest first), shown on the idle recite screen.
       val entry="$today • $sessionAyahs آية • دقة $accuracy% • "+"%02d:%02d".format(seconds/60,seconds%60)
       val hist=(listOf(entry)+cfg.s("sessionHistory","").split("\n").filter{it.isNotBlank()}).take(5)
       save("sessionHistory",hist.joinToString("\n"))
       // Repeated-mistake counts across sessions (top 20 kept), for review.
       if(sessionMistakes.isNotEmpty()){
        val counts=mutableMapOf<String,Int>()
        cfg.s("mistakeCounts","").split("\n").forEach{line->
         val kv=line.split("\t")
         if(kv.size==2)counts[kv[1]]=kv[0].toIntOrNull()?:0 }
        sessionMistakes.distinct().forEach{m->counts[m]=(counts[m]?:0)+1}
        val top=counts.entries.sortedByDescending{it.value}.take(20)
        save("mistakeCounts",top.joinToString("\n"){"${it.value}\t${it.key}"}) } } }
     else{
      if(ContextCompat.checkSelfPermission(ctx,Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
       perm.launch(Manifest.permission.RECORD_AUDIO);msg="وافق على الميكروفون ثم اضغط مرة أخرى"}
      else{running=true;seconds=0;msg="";sessionCorrect=0;sessionErrors=0;sessionAyahs=0;goalDone=false;streak=0;bestStreak=0
       countedCorrect.clear();countedError.clear();sessionMistakes.clear();hint="";lastProgress=System.currentTimeMillis();listen()} } },
    colors=ButtonDefaults.buttonColors(containerColor=if(running)Color(0xFFC0392B) else Gold,contentColor=if(running)Color.White else Color.Black),
    modifier=Modifier.size(76.dp),shape=CircleShape,contentPadding=PaddingValues(0.dp)){
    Icon(if(running)Icons.Default.Stop else Icons.Default.Mic,if(running)"إيقاف التسميع" else "بدء التسميع",modifier=Modifier.size(34.dp)) } }
 }
}
@Composable fun WeakestList(theme:ThemeDef,onReview:(Int,Int)->Unit){
 val weak by DAO.weakest().collectAsState(initial=emptyList())
 if(weak.isNotEmpty())Column{
  Text("الآيات الأضعف",color=Gold,fontWeight=FontWeight.Bold)
  weak.take(5).forEach{w->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
   Text("سورة ${w.surah} آية ${w.ayah} — ${w.c} خطأ",color=theme.text)
   TextButton(onClick={onReview(w.surah,w.ayah)}){Text("راجع الآن")} } } }
}

// ---------- Memorization ----------
@Composable fun MemorizeScreen(cfg:Cfg,theme:ThemeDef,ayahs:List<Ayah>,surahs:List<SurahInfo>){
 val ctx=LocalContext.current
 var surah by remember{mutableStateOf(1)}; var ayahNum by remember{mutableStateOf(1)}
 var hide by remember{mutableStateOf(cfg.f("hideRatio",0.5f))}
 var revealed by remember{mutableStateOf<Set<String>>(emptySet())}
 val ayah=ayahs.firstOrNull{it.surah==surah&&it.ayah==ayahNum}?:ayahs.first()
 val due by DAO.dueSrs(System.currentTimeMillis()).collectAsState(initial=emptyList())
 val challengeAyah=ayahs[(Calendar.getInstance().get(Calendar.DAY_OF_YEAR)*37)%ayahs.size]
 val challengeDone=cfg.s("challengeDone","")==todayKey()
 LazyColumn(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
  item{Text("الحفظ والمراجعة",style=MaterialTheme.typography.headlineSmall,color=theme.text)}
  item{Card(colors=CardDefaults.cardColors(containerColor=theme.card),modifier=Modifier.fillMaxWidth()){
   Column(Modifier.padding(12.dp)){
    Text("تحدي اليوم ${if(challengeDone)"✓ منجز" else ""}",color=Gold,fontWeight=FontWeight.Bold)
    Text("${surahs.getOrNull(challengeAyah.surah-1)?.name} ${challengeAyah.ayah}: ${challengeAyah.text}",color=theme.text)
    Button(onClick={save("challengeDone",todayKey())
     scope.launch{val st=DAO.stat(todayKey())?:DayStat(todayKey());DAO.upsertStat(st.copy(memorized=st.memorized+1))}}){Text("أنجزت التحدي")} } }}
  item{Text("مراجعة اليوم (${due.size})",color=Gold,fontWeight=FontWeight.Bold)}
  items(due.take(10)){c->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
   Text("سورة ${c.surah} آية ${c.ayah}",color=theme.text)
   Row{listOf("نسيت" to 1,"جيد" to 4,"ممتاز" to 5).forEach{(t,q)->
    TextButton(onClick={val(e,i,r)=sm2(c.ease,c.interval,c.reps,q)
     scope.launch{DAO.upsertSrs(c.copy(ease=e,interval=i,reps=r,due=System.currentTimeMillis()+i*86400000L))}}){Text(t)} } } } }
  item{
   Row(verticalAlignment=Alignment.CenterVertically){Text("سورة $surah",color=theme.text)
    Slider(surah.toFloat(),{surah=it.toInt();ayahNum=1},valueRange=1f..114f,modifier=Modifier.weight(1f))}
   Row(verticalAlignment=Alignment.CenterVertically){Text("آية $ayahNum",color=theme.text)
    Slider(ayahNum.toFloat(),{ayahNum=it.toInt()},valueRange=1f..Ayah.COUNTS[surah-1].toFloat(),modifier=Modifier.weight(1f))}
   Text("إخفاء: ${(hide*100).toInt()}%",color=theme.text)
   Row{listOf(0f,0.25f,0.5f,0.75f,1f).forEach{h->
    FilterChip(hide==h,{hide=h;saveF("hideRatio",h);revealed=emptySet()},label={Text("${(h*100).toInt()}%")}) } }
   AyahFlow(listOf(ayah),warshFont,28f,-1,theme,true,onLong={},hideRatio=hide,revealed=revealed,
    onWordTap={a,_-> // reveal all words of ayah progressively
     val words=a.text.split(" ").indices.map{"${a.global}:$it"}
     val next=words.firstOrNull{it !in revealed}; if(next!=null)revealed=revealed+next })
   Row{
    Button(onClick={scope.launch{DAO.upsertSrs(SrsCard("${ayah.surah}:${ayah.ayah}",ayah.surah,ayah.ayah))
     Toast.makeText(ctx,"أُضيفت لمقطع الحفظ والمراجعة",Toast.LENGTH_SHORT).show()}}){Text("احفظ هذه الآية")}
    Spacer(Modifier.width(8.dp))
    OutlinedButton(onClick={revealed=emptySet()}){Text("إعادة الإخفاء")} }
  }
 }
}

// ---------- Adhkar / Tasbih ----------
@Composable fun AdhkarScreen(theme:ThemeDef){
 val ctx=LocalContext.current
 val items=remember{try{val arr=JSONArray(ctx.assets.open("adhkar/adhkar.json").bufferedReader().readText())
  (0 until arr.length()).map{val o=arr.getJSONObject(it);Triple(o.getString("category"),o.getString("text"),o.getInt("count"))}}
  catch(e:Exception){emptyList()}}
 var cat by remember{mutableStateOf("الصباح")}
 val counts=remember{mutableStateMapOf<String,Int>()}
 Column(Modifier.fillMaxSize().padding(16.dp)){
  Text("الأذكار",style=MaterialTheme.typography.headlineSmall,color=theme.text)
  LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
   items(items.map{it.first}.distinct()){c->FilterChip(cat==c,{cat=c},label={Text(c)})} }
  LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)){
   items(items.filter{it.first==cat}){(c,text,target)->
    val key="$c:$text"; val n=counts[key]?:0
    Card(onClick={val v=n+1;counts[key]=v;if(v>=target)vibrate(ctx,120)},
     colors=CardDefaults.cardColors(containerColor=theme.card),modifier=Modifier.fillMaxWidth()){
     Column(Modifier.padding(16.dp)){
      Text(text,color=theme.text,fontSize=20.sp)
      Text("$n / $target ${if(n>=target)"✓" else ""}",color=Gold) } } } }
  TextButton(onClick={counts.clear()}){Text("إعادة ضبط اليوم")} }
}
@Composable fun TasbihScreen(theme:ThemeDef){
 val ctx=LocalContext.current
 var n by remember{mutableStateOf(ctx.getSharedPreferences("tasbih",0).getInt("total",0))}
 var target by remember{mutableStateOf(33)}
 Column(Modifier.fillMaxSize().padding(16.dp),horizontalAlignment=Alignment.CenterHorizontally,
  verticalArrangement=Arrangement.Center){
  Text("السبحة الإلكترونية",style=MaterialTheme.typography.headlineSmall,color=theme.text)
  Row{listOf(33,100,500).forEach{t->FilterChip(target==t,{target=t},label={Text("$t")})}}
  Spacer(Modifier.height(24.dp))
  Button(onClick={n++;ctx.getSharedPreferences("tasbih",0).edit().putInt("total",n).apply()
    if(n%target==0)vibrate(ctx,150)},
   modifier=Modifier.size(200.dp),shape=CircleShape,
   colors=ButtonDefaults.buttonColors(containerColor=theme.card)){
   Text("$n",fontSize=48.sp,color=Gold) }
  Text("الهدف $target • الإجمالي محفوظ",color=theme.text)
  TextButton(onClick={n=0;ctx.getSharedPreferences("tasbih",0).edit().putInt("total",0).apply()}){Text("تصفير")} }
}

// ---------- Prayer ----------
@Composable fun PrayerScreen(cfg:Cfg,theme:ThemeDef){
 val ctx=LocalContext.current
 var city by remember{mutableStateOf(CITIES[0])}
 var method by remember{mutableStateOf(0)}
 var lat by remember{mutableStateOf(city.lat)}; var lng by remember{mutableStateOf(city.lng)}
 var now by remember{mutableStateOf(System.currentTimeMillis())}
 LaunchedEffect(Unit){while(true){delay(1000);now=System.currentTimeMillis()}}
 val cal=Calendar.getInstance(); val tz=cal.timeZone.getOffset(now)/3600000.0
 val times=prayerTimes(lat,lng,tz,cal.get(Calendar.YEAR),cal.get(Calendar.MONTH)+1,cal.get(Calendar.DAY_OF_MONTH),METHODS[method])
 val (nextName,nextAt)=remember(now/60000,lat,lng,method){PrayerStore.save(ctx,lat,lng,method);PrayerStore.next(ctx)}
 val hijri=remember{val h=IslamicCalendar();"${h.get(Calendar.DAY_OF_MONTH)}/${h.get(Calendar.MONTH)+1}/${h.get(Calendar.YEAR)} هـ"}
 val perm=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){}
 Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
  verticalArrangement=Arrangement.spacedBy(8.dp)){
  Text("مواقيت الصلاة",style=MaterialTheme.typography.headlineSmall,color=theme.text)
  Text("الهجري: $hijri",color=Gold)
  Card(colors=CardDefaults.cardColors(containerColor=theme.card),modifier=Modifier.fillMaxWidth()){
   Column(Modifier.padding(16.dp)){
    Text("الصلاة القادمة: $nextName",color=theme.text,fontSize=20.sp,fontWeight=FontWeight.Bold)
    val diff=(nextAt-now)/1000
    Text("بعد ${diff/3600} ساعة و${(diff%3600)/60} دقيقة و${diff%60} ثانية",color=Gold) } }
  times.list().forEach{(name,h)->
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
    Text(name,color=if(name==nextName)Gold else theme.text,fontSize=20.sp)
    Text(fmtTime(h,cfg.b("arabicDigits",true)),color=theme.text,fontSize=20.sp) } }
  Text("حساب تقريبي، تحقق من مسجدك",color=theme.text.copy(alpha=0.7f),fontSize=13.sp)
  Text("المدينة",color=Gold)
  LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){items(CITIES){c->
   FilterChip(city==c,{city=c;lat=c.lat;lng=c.lng},label={Text(c.name)})}}
  Row{
   Button(onClick={
    perm.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.POST_NOTIFICATIONS))
    val lm=ctx.getSystemService(LocationManager::class.java)
    try{val loc=lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)?:lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
     if(loc!=null){lat=loc.latitude;lng=loc.longitude;Toast.makeText(ctx,"تم تحديد موقعك",Toast.LENGTH_SHORT).show()}
     else Toast.makeText(ctx,"الموقع غير متاح بعد",Toast.LENGTH_SHORT).show()}catch(e:SecurityException){
     Toast.makeText(ctx,"يلزم إذن الموقع",Toast.LENGTH_SHORT).show()} }){Text("موقعي GPS")}
   Spacer(Modifier.width(8.dp))
   Button(onClick={PrayerStore.save(ctx,lat,lng,method);PrayerStore.scheduleAll(ctx)
    Toast.makeText(ctx,"تمت جدولة تنبيهات الأذان",Toast.LENGTH_SHORT).show()}){Text("تفعيل الأذان")} }
  var latS by remember{mutableStateOf(lat.toString())}; var lngS by remember{mutableStateOf(lng.toString())}
  Row{OutlinedTextField(latS,{latS=it},label={Text("خط العرض")},modifier=Modifier.weight(1f))
   OutlinedTextField(lngS,{lngS=it},label={Text("خط الطول")},modifier=Modifier.weight(1f))
   Button(onClick={lat=latS.toDoubleOrNull()?:lat;lng=lngS.toDoubleOrNull()?:lng}){Text("طبّق")}}
  Text("طريقة الحساب",color=Gold)
  METHODS.forEachIndexed{i,m->Row(verticalAlignment=Alignment.CenterVertically){
   RadioButton(method==i,{method=i});Text(m.name,color=theme.text)}}
  Text("تنبيه كل صلاة",color=Gold)
  listOf("الفجر","الظهر","العصر","المغرب","العشاء").forEach{name->
   var mode by remember{mutableStateOf(ctx.getSharedPreferences("prayer",0).getString("adhan_$name","صوت")?:"صوت")}
   Row(verticalAlignment=Alignment.CenterVertically){
    Text(name,color=theme.text,modifier=Modifier.width(70.dp))
    listOf("صوت","اهتزاز","صامت").forEach{md->
     FilterChip(mode==md,{mode=md;ctx.getSharedPreferences("prayer",0).edit().putString("adhan_$name",md).apply()},
      label={Text(md)}) } } }
 }
}

// ---------- Qibla ----------
@Composable fun QiblaScreen(theme:ThemeDef){
 val ctx=LocalContext.current
 var azimuth by remember{mutableStateOf(0f)}
 var accuracy by remember{mutableStateOf(SensorManager.SENSOR_STATUS_ACCURACY_HIGH)}
 val (lat,lng,_)=remember{PrayerStore.load(ctx)}
 val bearing=remember(lat,lng){qiblaBearing(lat,lng)}
 DisposableEffect(Unit){
  val sm=ctx.getSystemService(SensorManager::class.java)
  val sensor=sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
  val listener=object:SensorEventListener{
   var smooth=0f
   override fun onSensorChanged(e:SensorEvent){
    val r=FloatArray(9);SensorManager.getRotationMatrixFromVector(r,e.values)
    val o=FloatArray(3);SensorManager.getOrientation(r,o)
    var deg=Math.toDegrees(o[0].toDouble()).toFloat(); if(deg<0)deg+=360f
    // low-pass with wrap handling
    var diff=deg-smooth; if(diff>180)diff-=360; if(diff<-180)diff+=360
    smooth=(smooth+diff*0.15f+360)%360; azimuth=smooth }
   override fun onAccuracyChanged(s:Sensor?,a:Int){accuracy=a} }
  if(sensor!=null)sm.registerListener(listener,sensor,SensorManager.SENSOR_DELAY_UI)
  onDispose{sm.unregisterListener(listener)} }
 val diff=((bearing-azimuth+540)%360)-180
 val aligned=kotlin.math.abs(diff)<5
 LaunchedEffect(aligned){if(aligned)vibrate(ctx,80)}
 Column(Modifier.fillMaxSize().padding(16.dp),horizontalAlignment=Alignment.CenterHorizontally,
  verticalArrangement=Arrangement.Center){
  Text("القبلة",style=MaterialTheme.typography.headlineSmall,color=theme.text)
  Text("زاوية القبلة: ${bearing.toInt()}° • اتجاهك: ${azimuth.toInt()}°",color=theme.text)
  if(accuracy<=SensorManager.SENSOR_STATUS_ACCURACY_LOW)
   Text("حرّك الهاتف على شكل 8 لمعايرة البوصلة",color=Color(0xFFFFC107))
  Box(Modifier.size(260.dp).clip(CircleShape).background(theme.card),contentAlignment=Alignment.Center){
   Icon(Icons.Default.Navigation,null,tint=if(aligned)Color(0xFF4CAF50) else Gold,
    modifier=Modifier.size(140.dp).rotate(diff.toFloat())) }
  Text(if(aligned)"أنت متوجه نحو القبلة ✓" else "أدر الهاتف حتى يستقيم السهم",color=if(aligned)Color(0xFF4CAF50) else theme.text)
 }
}

// ---------- Stats / Khatma ----------
@Composable fun StatsScreen(theme:ThemeDef,ayahs:List<Ayah>){
 val stats by DAO.stats().collectAsState(initial=emptyList())
 val srsCount by DAO.srsCount().collectAsState(initial=0)
 val errors by DAO.errors().collectAsState(initial=emptyList())
 // streak
 val days=stats.map{it.day}.toSet(); var streak=0
 val cal=Calendar.getInstance()
 while(true){val k=SimpleDateFormat("yyyy-MM-dd",Locale.US).format(cal.time)
  if(k in days){streak++;cal.add(Calendar.DAY_OF_YEAR,-1)}else break}
 Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
  verticalArrangement=Arrangement.spacedBy(10.dp)){
  Text("الإحصائيات",style=MaterialTheme.typography.headlineSmall,color=theme.text)
  Text("آيات في الحفظ: $srsCount • أخطاء مسجلة: ${errors.size}",color=theme.text)
  Text("السلسلة اليومية: $streak يوم",color=Gold)
  Text("نشاط آخر 7 أيام (كلمات)",color=Gold,fontWeight=FontWeight.Bold)
  val last7=stats.take(7).reversed(); val maxW=(last7.maxOfOrNull{it.words}?:1).coerceAtLeast(1)
  Row(Modifier.fillMaxWidth().height(120.dp),horizontalArrangement=Arrangement.SpaceEvenly,
   verticalAlignment=Alignment.Bottom){
   last7.forEach{s->Column(horizontalAlignment=Alignment.CenterHorizontally){
    Box(Modifier.width(28.dp).height((10+90*s.words/maxW).dp).background(Gold,RoundedCornerShape(6.dp)))
    Text(s.day.takeLast(2),color=theme.text,fontSize=11.sp) } } }
  Text("نسبة الحفظ لكل سورة (تقريبية من بطاقات المراجعة)",color=Gold,fontWeight=FontWeight.Bold)
  Text("إجمالي الآيات المحفوظة $srsCount من 6236 (${srsCount*100/6236}%)",color=theme.text)
  WeakestList(theme){_,_->}
 }
}
@Composable fun KhatmaScreen(cfg:Cfg,theme:ThemeDef){
 val ctx=LocalContext.current
 var days by remember{mutableStateOf(cfg.i("khatmaDays",30))}
 var wirdPages by remember{mutableStateOf(cfg.i("wirdPages",4))}
 var wirdTime by remember{mutableStateOf(cfg.s("wirdTime","06:00"))}
 val donePages=cfg.i("lastPage",1)
 Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
  verticalArrangement=Arrangement.spacedBy(10.dp)){
  Text("الخطة والختمة",style=MaterialTheme.typography.headlineSmall,color=theme.text)
  Row{listOf(7,15,30,60).forEach{d->FilterChip(days==d,{days=d;saveI("khatmaDays",d)},label={Text("$d يوم")})}}
  Text("صفحات يوميا للختمة: ${604/days} صفحة (تقريبا)",color=theme.text)
  Text("تقدمك: صفحة $donePages من 604 (${donePages*100/604}%)",color=Gold)
  LinearProgressIndicator(progress={donePages/604f},modifier=Modifier.fillMaxWidth(),color=Gold)
  if(donePages>=604)Text("شارة: أول ختمة 🏅",color=Gold)
  Text("الورد اليومي",color=Gold,fontWeight=FontWeight.Bold)
  Row(verticalAlignment=Alignment.CenterVertically){
   Text("صفحات: $wirdPages",color=theme.text)
   Slider(wirdPages.toFloat(),{wirdPages=it.toInt();saveI("wirdPages",wirdPages)},valueRange=1f..40f,modifier=Modifier.weight(1f)) }
  OutlinedTextField(wirdTime,{wirdTime=it},label={Text("وقت التذكير HH:mm")})
  Button(onClick={save("wirdTime",wirdTime)
   val parts=wirdTime.split(":"); val h=parts.getOrNull(0)?.toIntOrNull()?:6; val m=parts.getOrNull(1)?.toIntOrNull()?:0
   val t=Calendar.getInstance().apply{set(Calendar.HOUR_OF_DAY,h);set(Calendar.MINUTE,m);set(Calendar.SECOND,0)
    if(timeInMillis<=System.currentTimeMillis())add(Calendar.DAY_OF_YEAR,1)}
   val am=ctx.getSystemService(AlarmManager::class.java)
   val pi=PendingIntent.getBroadcast(ctx,777,Intent(ctx,AlarmReceiver::class.java).putExtra("name","الورد اليومي"),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
   try{am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,t.timeInMillis,pi)}
   catch(e:Exception){am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,t.timeInMillis,pi)}
   Toast.makeText(ctx,"تم ضبط تذكير الورد",Toast.LENGTH_SHORT).show()}){Text("ضبط التذكير")}
 }
}

// ---------- Settings ----------
@Composable fun SettingsScreen(cfg:Cfg,theme:ThemeDef){
 val ctx=LocalContext.current
 val riwaya=cfg.s("riwaya","warsh")
 val reciters=remember(riwaya){QuranRepo.reciters(ctx).filter{it.riwaya==riwaya}}
 var downloadMsg by remember{mutableStateOf("")}
 val exportLauncher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")){uri->
  if(uri!=null)scope.launch(Dispatchers.IO){
   val marks=DAO.bookmarks()
   // snapshot via first emission
   val list=marks.first()
   val arr=JSONArray(); list.forEach{arr.put(JSONObject().put("surah",it.surah).put("ayah",it.ayah).put("note",it.note).put("favorite",it.favorite))}
   val json=JSONObject().put("bookmarks",arr)
    .put("lastPage",cfg.i("lastPage",1)).put("riwaya",riwaya)
   ctx.contentResolver.openOutputStream(uri)?.use{it.write(json.toString().toByteArray())}
   withContext(Dispatchers.Main){Toast.makeText(ctx,"تم التصدير",Toast.LENGTH_SHORT).show()} } }
 val importLauncher=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
  if(uri!=null)scope.launch(Dispatchers.IO){
   try{val txt=ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()?:""
    val json=JSONObject(txt); val arr=json.optJSONArray("bookmarks")?:JSONArray()
    for(i in 0 until arr.length()){val o=arr.getJSONObject(i)
     DAO.addBookmark(Bookmark(surah=o.getInt("surah"),ayah=o.getInt("ayah"),note=o.optString("note"),favorite=o.optBoolean("favorite")))}
    withContext(Dispatchers.Main){Toast.makeText(ctx,"تمت الاستعادة",Toast.LENGTH_SHORT).show()}
   }catch(e:Exception){withContext(Dispatchers.Main){Toast.makeText(ctx,"ملف غير صالح",Toast.LENGTH_SHORT).show()}} } }
 Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
  verticalArrangement=Arrangement.spacedBy(10.dp)){
  Text("الإعدادات",style=MaterialTheme.typography.headlineSmall,color=theme.text)
  Text("الرواية",color=Gold,fontWeight=FontWeight.Bold)
  Row{listOf("warsh" to "ورش عن نافع","hafs" to "حفص عن عاصم").forEach{(v,t)->
   FilterChip(riwaya==v,{save("riwaya",v);saveI("reciter",0)},label={Text(t)})}}
  Text("القارئ (${if(riwaya=="warsh")"قرّاء ورش فقط" else "قرّاء حفص فقط"})",color=Gold,fontWeight=FontWeight.Bold)
  reciters.forEachIndexed{i,r->Row(verticalAlignment=Alignment.CenterVertically){
   RadioButton(cfg.i("reciter",0)==i,{saveI("reciter",i)})
   Text(r.name+(if(r.urlTemplate.isBlank())" — ضع روابطه في reciters.json" else ""),color=theme.text)}}
  Text("تحميل سورة أوفلاين",color=Gold,fontWeight=FontWeight.Bold)
  var dlSurah by remember{mutableStateOf(1)}
  Row(verticalAlignment=Alignment.CenterVertically){
   Text("سورة $dlSurah",color=theme.text)
   Slider(dlSurah.toFloat(),{dlSurah=it.toInt()},valueRange=1f..114f,modifier=Modifier.weight(1f))
   Button(onClick={
    val rec=reciters.getOrNull(cfg.i("reciter",0))
    if(rec==null||rec.urlTemplate.isBlank()){downloadMsg="لا روابط صوت لهذه الرواية بعد"}
    else scope.launch(Dispatchers.IO){
     val ayahs=QuranRepo.load(ctx,riwaya)?.filter{it.surah==dlSurah}?:emptyList()
     val dir=File(ctx.filesDir,"audio/$riwaya/${rec.name.hashCode()}").apply{mkdirs()}
     var done=0
     for(a in ayahs){ val f=File(dir,"${a.global}.mp3")
      if(!f.exists())try{URL(rec.url(a)).openStream().use{input->f.outputStream().use{input.copyTo(it)}}}catch(e:Exception){}
      done++; withContext(Dispatchers.Main){downloadMsg="تحميل $done/${ayahs.size}"} }
     withContext(Dispatchers.Main){downloadMsg="اكتمل تحميل سورة $dlSurah (${ayahs.size} آية) في ${dir.name}"} } }){Text("حمّل")} }
  if(downloadMsg.isNotBlank())Text(downloadMsg,color=theme.text)
  TextButton(onClick={val dir=File(ctx.filesDir,"audio");val size=dir.walkTopDown().filter{it.isFile}.sumOf{it.length()}
   downloadMsg="حجم التحميلات: ${size/1024} KB — اضغط حذف لمسحها"}){Text("إدارة التحميلات")}
  TextButton(onClick={File(ctx.filesDir,"audio").deleteRecursively();downloadMsg="حُذفت التحميلات"}){Text("حذف التحميلات")}
  Text("الخط",color=Gold,fontWeight=FontWeight.Bold)
  Row{listOf("riwaya" to "خط الرواية","naskh" to "نسخ بسيط").forEach{(v,t)->
   FilterChip(cfg.s("font","riwaya")==v,{save("font",v)},label={Text(t)})}}
  Text("حجم الخط",color=Gold,fontWeight=FontWeight.Bold)
  Row{listOf("صغير" to 20f,"متوسط" to 24f,"كبير" to 30f,"كبير جدا" to 36f).forEach{(t,v)->
   FilterChip(cfg.f("fontSize",24f)==v,{saveF("fontSize",v)},label={Text(t)})}}
  Slider(cfg.f("fontSize",24f),{saveF("fontSize",it)},valueRange=18f..40f)
  Text("وضع العرض",color=Gold,fontWeight=FontWeight.Bold)
  Row{listOf("pager" to "صفحات مصحف","scroll" to "تمرير متواصل").forEach{(v,t)->
   FilterChip(cfg.s("viewMode","pager")==v,{save("viewMode",v)},label={Text(t)})}}
  Text("المظهر",color=Gold,fontWeight=FontWeight.Bold)
  Row{THEMES.forEachIndexed{i,t->FilterChip(cfg.i("theme",0)==i,{saveI("theme",i)},label={Text(t.name)})}}
  Text("بداية التلاوة",color=Gold,fontWeight=FontWeight.Bold)
  var recSurah by remember{mutableStateOf(cfg.i("reciteSurah",1))}
  var recAyah by remember{mutableStateOf(cfg.i("reciteAyah",1))}
  Row(verticalAlignment=Alignment.CenterVertically){
   Text("سورة $recSurah",color=theme.text)
   Slider(recSurah.toFloat(),{recSurah=it.toInt();recAyah=1;saveI("reciteSurah",recSurah);saveI("reciteAyah",1)},
    valueRange=1f..114f,modifier=Modifier.weight(1f)) }
  Row(verticalAlignment=Alignment.CenterVertically){
   Text("آية $recAyah",color=theme.text)
   Slider(recAyah.toFloat(),{recAyah=it.toInt();saveI("reciteAyah",recAyah)},
    valueRange=1f..(Ayah.COUNTS[recSurah-1]).toFloat(),modifier=Modifier.weight(1f)) }
  Text("حساسية التصحيح",color=Gold,fontWeight=FontWeight.Bold)
  Row{listOf("منخفضة","متوسطة","عالية").forEach{s->
   FilterChip(cfg.s("sensitivity","متوسطة")==s,{save("sensitivity",s)},label={Text(s)})}}
  Row(verticalAlignment=Alignment.CenterVertically){
   Text("إخفاء الكلمات القادمة في التسميع",color=theme.text,modifier=Modifier.weight(1f))
   Switch(cfg.b("hideUpcoming",false),{saveB("hideUpcoming",it)})}
  Row(verticalAlignment=Alignment.CenterVertically){
   Text("اهتزاز عند الخطأ في التسميع",color=theme.text,modifier=Modifier.weight(1f))
   Switch(cfg.b("vibrateOnError",true),{saveB("vibrateOnError",it)})}
  Row(verticalAlignment=Alignment.CenterVertically){
   Text("تلميح الكلمة بعد ٨ ثواني صمت",color=theme.text,modifier=Modifier.weight(1f))
   Switch(cfg.b("silenceHint",true),{saveB("silenceHint",it)})}
  Text("هدف جلسة التسميع (آيات)",color=Gold,fontWeight=FontWeight.Bold)
  Row{listOf(0 to "بدون",5 to "5",10 to "10",20 to "20").forEach{(n,t)->
   FilterChip(cfg.i("reciteGoal",10)==n,{saveI("reciteGoal",n)},label={Text(t)})}}
  Text("هدف اليوم في التسميع (آيات)",color=Gold,fontWeight=FontWeight.Bold)
  Row{listOf(0 to "بدون",10 to "10",20 to "20",30 to "30",50 to "50").forEach{(n,t)->
   FilterChip(cfg.i("dailyReciteGoal",20)==n,{saveI("dailyReciteGoal",n)},label={Text(t)})}}
  Text("هدف الأسبوع في التسميع (آيات)",color=Gold,fontWeight=FontWeight.Bold)
  Row{listOf(0 to "بدون",50 to "50",100 to "100",150 to "150",200 to "200").forEach{(n,t)->
   FilterChip(cfg.i("weeklyReciteGoal",100)==n,{saveI("weeklyReciteGoal",n)},label={Text(t)})}}
  Text("تكرار الآية (مرات)",color=Gold,fontWeight=FontWeight.Bold)
  Row{listOf(1,3,5,10).forEach{n->FilterChip(cfg.i("repeat",3)==n,{saveI("repeat",n)},label={Text("$n")})}}
  Text("مؤقت النوم",color=Gold,fontWeight=FontWeight.Bold)
  Row{listOf(0 to "بدون",15 to "15د",30 to "30د",60 to "60د").forEach{(m,t)->
   FilterChip(cfg.i("sleepMin",0)==m,{saveI("sleepMin",m)
    if(m>0)scope.launch{delay(m*60000L);com.barbar.tilawa.audio.AudioCtl.pause()}},label={Text(t)})}}
  Row(verticalAlignment=Alignment.CenterVertically){
   Text("أرقام عربية ١٢٣",color=theme.text,modifier=Modifier.weight(1f))
   Switch(cfg.b("arabicDigits",true),{saveB("arabicDigits",it)})}
  Text("النسخ الاحتياطي",color=Gold,fontWeight=FontWeight.Bold)
  Row{Button(onClick={exportLauncher.launch("tilawa-backup.json")}){Text("تصدير")}
   Spacer(Modifier.width(8.dp))
   OutlinedButton(onClick={importLauncher.launch(arrayOf("application/json"))}){Text("استعادة")}}
  Text("مصدر النص",color=Gold,fontWeight=FontWeight.Bold)
  Text("حفص: Tanzil عبر AlQuran Cloud (quran-uthmani). ورش: fawazahmed0 Quran API (ara-quranwarsh). التفسير الميسر والترجمة: AlQuran Cloud.",color=theme.text)
  Text("حول التطبيق",color=Gold,fontWeight=FontWeight.Bold)
  Text("تلاوة 1.0 — بلا إعلانات، بلا تتبع، بياناتك محلية.",color=theme.text)
 }
}

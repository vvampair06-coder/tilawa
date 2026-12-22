package com.barbar.tilawa

import android.Manifest
import android.content.*
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.core.content.FileProvider
import androidx.datastore.preferences.core.*
import androidx.navigation.compose.*
import com.barbar.tilawa.audio.AudioCtl
import com.barbar.tilawa.data.*
import com.barbar.tilawa.domain.Arabic
import com.barbar.tilawa.ui.*
import kotlinx.coroutines.*
import org.json.*
import java.io.File

class Cfg(val prefs:Map<String,Any?>){
 fun s(k:String,d:String)=(prefs[k] as? String)?:d
 fun i(k:String,d:Int)=(prefs[k] as? Int)?:d
 fun f(k:String,d:Float)=(prefs[k] as? Float)?:d
 fun b(k:String,d:Boolean)=(prefs[k] as? Boolean)?:d
}
lateinit var PREFS:Prefs
lateinit var DAO:TilawaDao
val scope=CoroutineScope(Dispatchers.Main+SupervisorJob())
fun save(k:String,v:String){scope.launch{PREFS.set(k,v)}}
fun saveI(k:String,v:Int){scope.launch{PREFS.setInt(k,v)}}
fun saveF(k:String,v:Float){scope.launch{PREFS.setFloat(k,v)}}
fun saveB(k:String,v:Boolean){scope.launch{PREFS.setBool(k,v)}}

class MainActivity:ComponentActivity(){
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState)
  PREFS=Prefs.get(this); DAO=TilawaDb.get(this).dao()
  setContent{ App() } }
}

@Composable fun App(){
 val ctx=LocalContext.current
 val prefMap by PREFS.flow.collectAsState(initial=emptyPreferences())
 val cfg=remember(prefMap){Cfg(prefMap.asMap().mapKeys{it.key.name})}
 val theme=THEMES[cfg.i("theme",0).coerceIn(0,3)]
 CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl){
 TilawaTheme(theme){
  val nav=rememberNavController()
  val riwaya=cfg.s("riwaya","warsh")
  var loadState by remember(riwaya){mutableStateOf<Pair<Boolean,List<Ayah>?>>(false to null)}
  LaunchedEffect(riwaya){ loadState=false to null
   val loaded=withContext(Dispatchers.IO){runCatching{QuranRepo.load(ctx,riwaya)}.getOrNull()}
   loadState=true to loaded }
  val ayahs=loadState.second
  val surahs=remember{runCatching{QuranRepo.surahs(ctx)}.getOrDefault(emptyList())}
  val curRoute=nav.currentBackStackEntryAsState().value?.destination?.route
  Scaffold(bottomBar={ if(ayahs!=null){
   NavigationBar(containerColor=theme.card){
    listOf("home" to Icons.Default.Home,"mushaf" to Icons.Default.MenuBook,"search" to Icons.Default.Search,
     "adhkar" to Icons.Default.Favorite,"settings" to Icons.Default.Settings).forEach{(r,ic)->
     NavigationBarItem(selected=curRoute==r||curRoute?.startsWith("$r/")==true,onClick={nav.navigate(r){launchSingleTop=true}},
      icon={Icon(ic,null)},label={Text(when(r){"home"->"الرئيسية";"mushaf"->"المصحف";"search"->"البحث";"adhkar"->"الأذكار";else->"الإعدادات"})}) }
   } } }){pad->
   Box(Modifier.padding(pad).fillMaxSize().background(theme.bg)){
   if(!loadState.first){
    Column(Modifier.fillMaxSize().padding(24.dp),verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally){
     CircularProgressIndicator(color=Gold); Spacer(Modifier.height(16.dp))
     Text("جار تحميل المصحف...",color=theme.text) }
   } else if(ayahs==null){
    Column(Modifier.fillMaxSize().padding(24.dp),verticalArrangement=Arrangement.Center){
     Text("ملف الرواية ناقص",style=MaterialTheme.typography.headlineMedium,color=Gold)
     Text("تعذر تحميل assets/quran/$riwaya.json من داخل التطبيق. لن يُعرض نص رواية أخرى.",color=theme.text)
     QuranRepo.lastError?.let{Text(it,color=theme.text)}
     Button(onClick={save("riwaya",if(riwaya=="warsh")"hafs" else "warsh")}){Text("بدّل الرواية")} }
   } else {
   NavHost(nav,"home"){
    composable("home"){HomeScreen(nav,cfg,theme,surahs)}
    composable("mushaf"){MushafScreen(cfg,theme,ayahs,surahs)}
    composable("mushaf/{page}"){MushafScreen(cfg,theme,ayahs,surahs,it.arguments?.getString("page")?.toIntOrNull())}
    composable("surahs"){SurahList(nav,theme,surahs)}
    composable("juz"){JuzScreen(nav,theme,ayahs)}
    composable("search"){SearchScreen(nav,cfg,theme,ayahs,surahs)}
    composable("bookmarks"){BookmarksScreen(nav,theme,ayahs,surahs)}
    composable("memorize"){MemorizeScreen(cfg,theme,ayahs,surahs)}
    composable("recite"){ReciteScreen(cfg,theme,ayahs,surahs)}
    composable("adhkar"){AdhkarScreen(theme)}
    composable("prayer"){PrayerScreen(cfg,theme)}
    composable("tasbih"){TasbihScreen(theme)}
    composable("qibla"){QiblaScreen(theme)}
    composable("stats"){StatsScreen(theme,ayahs)}
    composable("khatma"){KhatmaScreen(cfg,theme)}
    composable("settings"){SettingsScreen(cfg,theme)}
   } } } } } }
}

@Composable fun CardBtn(title:String,icon:androidx.compose.ui.graphics.vector.ImageVector,theme:ThemeDef,onClick:()->Unit){
 Card(onClick=onClick,modifier=Modifier.fillMaxWidth().heightIn(min=64.dp),
  shape=RoundedCornerShape(24.dp),colors=CardDefaults.cardColors(containerColor=theme.card)){
  Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically){
   Icon(icon,null,tint=Gold); Spacer(Modifier.width(12.dp))
   Text(title,color=theme.text,style=MaterialTheme.typography.titleMedium) } } }

@Composable fun HomeScreen(nav:androidx.navigation.NavController,cfg:Cfg,theme:ThemeDef,surahs:List<SurahInfo>){
 val lastPage=cfg.i("lastPage",1)
 LazyColumn(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
  item{Text(stringResource(R.string.app_name),style=MaterialTheme.typography.displaySmall,color=theme.text,fontWeight=FontWeight.Bold)
   Text("رواية ${if(cfg.s("riwaya","warsh")=="warsh")"ورش عن نافع" else "حفص عن عاصم"}",color=Gold)}
  item{CardBtn("متابعة القراءة — صفحة $lastPage",Icons.Default.PlayArrow,theme){nav.navigate("mushaf/$lastPage")}}
  val items=listOf(
   Triple("السور","surahs",Icons.Default.MenuBook),
   Triple("الأجزاء والصفحات","juz",Icons.Default.List),
   Triple("البحث","search",Icons.Default.Search),
   Triple("العلامات","bookmarks",Icons.Default.Bookmark),
   Triple("الحفظ والمراجعة","memorize",Icons.Default.CheckCircle),
   Triple("التلاوة والتصحيح","recite",Icons.Default.Mic),
   Triple("الأذكار","adhkar",Icons.Default.Favorite),
   Triple("مواقيت الصلاة","prayer",Icons.Default.DateRange),
   Triple("السبحة","tasbih",Icons.Default.Refresh),
   Triple("القبلة","qibla",Icons.Default.Navigation),
   Triple("الإحصائيات","stats",Icons.Default.Info),
   Triple("الخطة والختمة","khatma",Icons.Default.Star),
   Triple("الإعدادات","settings",Icons.Default.Settings))
  items(items){(t,r,ic)->CardBtn(t,ic,theme){nav.navigate(r)}}
 }
}
@Composable fun SurahList(nav:androidx.navigation.NavController,theme:ThemeDef,surahs:List<SurahInfo>){
 var q by remember{mutableStateOf("")}
 Column(Modifier.fillMaxSize().padding(16.dp)){
  OutlinedTextField(q,{q=it},label={Text("ابحث بالاسم أو الرقم")},modifier=Modifier.fillMaxWidth())
  LazyColumn{items(surahs.filter{it.name.contains(q)||it.number.toString()==q}){s->
   CardBtn("${s.number}. ${s.name} — ${s.ayahs} آية — صفحة ${s.page}",Icons.Default.MenuBook,theme){nav.navigate("mushaf/${s.page}")} } } }
}
@Composable fun JuzScreen(nav:androidx.navigation.NavController,theme:ThemeDef,ayahs:List<Ayah>){
 var page by remember{mutableStateOf("")}
 Column(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
  Row{OutlinedTextField(page,{page=it.filter{c->c.isDigit()}},label={Text("رقم الصفحة 1-604")},modifier=Modifier.weight(1f))
   Button(onClick={page.toIntOrNull()?.let{nav.navigate("mushaf/${it.coerceIn(1,604)}")}},modifier=Modifier.padding(top=8.dp)){Text("اذهب")}}
  LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)){
   items((1..30).toList()){j->val first=ayahs.firstOrNull{it.juz==j}
    CardBtn("الجزء $j — صفحة ${first?.page?:1}",Icons.Default.Bookmark,theme){nav.navigate("mushaf/${first?.page?:1}")} } } }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable fun MushafScreen(cfg:Cfg,theme:ThemeDef,ayahs:List<Ayah>,surahs:List<SurahInfo>,startPage:Int?=null){
 val ctx=LocalContext.current
 val riwaya=cfg.s("riwaya","warsh")
 val font=if(cfg.s("font","riwaya")=="naskh")naskhFont else if(riwaya=="warsh")warshFont else hafsFont
 val sizes=listOf(20,24,30,36); val fontSize=cfg.f("fontSize",24f)
 val mode=cfg.s("viewMode","pager")
 var playing by remember{mutableStateOf(-1)}
 var menuAyah by remember{mutableStateOf<Ayah?>(null)}
 var rangeStart by remember{mutableStateOf<Ayah?>(null)}
 val reciters=remember{QuranRepo.reciters(ctx).filter{it.riwaya==riwaya}}
 val reciter=reciters.getOrNull(cfg.i("reciter",0))?:reciters.firstOrNull()
 fun listen(from:Ayah,to:Ayah?=null,repeat:Int=0){
  if(reciter==null||reciter.urlTemplate.isBlank()){
   Toast.makeText(ctx,"ضع روابط صوت هذه الرواية في assets/audio/reciters.json",Toast.LENGTH_LONG).show();return}
  val list=ayahs.filter{it.global in from.global..(to?.global?:from.global)}
  AudioCtl.onAyah={idx->playing=list.getOrNull(idx)?.global?:-1}
  AudioCtl.playUrls(ctx,list.map{reciter.url(it)},0,cfg.f("speed",1f),repeat,list.size-1)
 }
 Column(Modifier.fillMaxSize()){
  if(mode=="pager"){
   val pager=rememberPagerState(initialPage=((startPage?:cfg.i("lastPage",1))-1).coerceIn(0,603)){604}
   LaunchedEffect(pager.currentPage){saveI("lastPage",pager.currentPage+1)}
   val pageAyahs=ayahs.filter{it.page==pager.currentPage+1}
   PageHeader(theme,pageAyahs,surahs)
   HorizontalPager(pager,Modifier.weight(1f),reverseLayout=true){p->
    val list=ayahs.filter{it.page==p+1}
    LazyColumn(Modifier.fillMaxSize().padding(16.dp)){
     item{AyahFlow(list,font,fontSize,playing,theme,cfg.b("arabicDigits",true),
      onLong={menuAyah=it})} } }
   Row(Modifier.fillMaxWidth().padding(8.dp),horizontalArrangement=Arrangement.SpaceBetween){
    TextButton(onClick={scope.launch{pager.animateScrollToPage((pager.currentPage-1).coerceAtLeast(0))}}){Text("السابق")}
    Text("${pager.currentPage+1} / 604",color=theme.text)
    TextButton(onClick={scope.launch{pager.animateScrollToPage((pager.currentPage+1).coerceAtMost(603))}}){Text("التالي")} }
  } else {
   val first=ayahs.indexOfFirst{it.page==(startPage?:cfg.i("lastPage",1))}.coerceAtLeast(0)
   val listState=rememberLazyListState(first)
   LaunchedEffect(listState.firstVisibleItemIndex){
    ayahs.getOrNull(listState.firstVisibleItemIndex)?.let{saveI("lastPage",it.page)} }
   LazyColumn(state=listState,modifier=Modifier.weight(1f).padding(16.dp)){
    items(ayahs,key={it.global}){a->
     AyahFlow(listOf(a),font,fontSize,playing,theme,cfg.b("arabicDigits",true),onLong={menuAyah=a}) } }
  }
  // audio bar
  Row(Modifier.fillMaxWidth().background(theme.card).padding(8.dp),
   horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
   IconButton(onClick={AudioCtl.pause()}){Icon(Icons.Default.Pause,"إيقاف مؤقت للصوت",tint=Gold)}
   IconButton(onClick={AudioCtl.resume()}){Icon(Icons.Default.PlayArrow,"تشغيل الصوت",tint=Gold)}
   IconButton(onClick={AudioCtl.stop();playing=-1}){Icon(Icons.Default.Stop,"إيقاف الصوت",tint=Gold)}
   Text("${cfg.f("speed",1f)}x",color=theme.text)
   Slider(cfg.f("speed",1f),{saveF("speed",it);AudioCtl.setSpeed(it)},valueRange=0.75f..1.5f,modifier=Modifier.width(110.dp))
  }
 }
 menuAyah?.let{a->
  AyahMenu(a,theme,surahs,onDismiss={menuAyah=null},
   onListen={listen(a);menuAyah=null},
   onRepeat={listen(a,a,cfg.i("repeat",3));menuAyah=null},
   onRange={ if(rangeStart==null){rangeStart=a;Toast.makeText(ctx,"اختر آية النهاية بالضغط المطول",Toast.LENGTH_SHORT).show()}
    else{listen(rangeStart!!,a);rangeStart=null};menuAyah=null })
 }
}
@Composable fun PageHeader(theme:ThemeDef,list:List<Ayah>,surahs:List<SurahInfo>){
 val a=list.firstOrNull()?:return
 val s=surahs.getOrNull(a.surah-1)
 Row(Modifier.fillMaxWidth().background(theme.card).padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween){
  Text(s?.name?:"",color=theme.text,fontWeight=FontWeight.Bold)
  Text("صفحة ${a.page} • جزء ${a.juz} • حزب ${a.hizb}",color=theme.text) }
}
fun arabicNum(n:Int,arabic:Boolean)=if(arabic)n.toString().map{"٠١٢٣٤٥٦٧٨٩"[it-'0']}.joinToString("") else n.toString()

@OptIn(ExperimentalFoundationApi::class)
@Composable fun AyahFlow(list:List<Ayah>,font:androidx.compose.ui.text.font.FontFamily,size:Float,
 playing:Int,theme:ThemeDef,arabicDigits:Boolean,onLong:(Ayah)->Unit,
 wordStates:Map<Int,List<com.barbar.tilawa.domain.WordState>> = emptyMap(),hideRatio:Float=0f,
 revealed:Set<String> = emptySet(),onWordTap:((Ayah,Int)->Unit)?=null,currentAyah:Int=-1,currentWord:Int=-1,
 flowing:Boolean=false,hideUpcoming:Boolean=false){
 // flowing=true: the whole page is one long connected text (many lines, like a mushaf page).
 // Otherwise one block per ayah so long-press can open that ayah's menu.
 val chunks=if(flowing)listOf(list) else list.map{listOf(it)}
 Column{
 for(chunk in chunks){
  val annotated=buildAnnotatedString{
   for(a in chunk){
    val words=a.text.split(" ")
    val states=wordStates[a.global]
    words.forEachIndexed{i,w->
     val upcoming=hideUpcoming && currentAyah>=0 && (a.global>currentAyah || (a.global==currentAyah && i>currentWord))
     val hidden=upcoming || (hideRatio>0f && (i*37%100)<(hideRatio*100) && "${a.global}:$i" !in revealed)
     val st=states?.getOrNull(i)
     val color=when{hidden->Color.Transparent
      st==com.barbar.tilawa.domain.WordState.ERROR->Color(0xFFE53935)
      st==com.barbar.tilawa.domain.WordState.HESITANT->Color(0xFFFF9800)
      else->theme.text}
     // Gray highlight: light over the whole current ayah, strong over the current word.
     val gray=if(theme.dark)Color.White else Color.Black
     val bg=when{a.global==currentAyah&&i==currentWord->gray.copy(alpha=0.32f)
      a.global==currentAyah->gray.copy(alpha=0.12f)
      a.global==playing->gray.copy(alpha=0.12f)
      else->Color.Transparent}
     withStyle(SpanStyle(color=color,background=bg)){append(if(hidden&&!upcoming)"▁▁▁" else w)}
     append(" ") }
    withStyle(SpanStyle(color=Gold,fontSize=(size*0.75f).sp)){append("۝${arabicNum(a.ayah,arabicDigits)} ")}
    if(a.sajda)withStyle(SpanStyle(color=Gold)){append("۩ ")}
   }
  }
  val first=chunk.firstOrNull()
  Text(annotated,fontFamily=font,fontSize=size.sp,lineHeight=(size*1.9f).sp,
   textAlign=TextAlign.Justify,
   modifier=Modifier.fillMaxWidth().combinedClickable(
    onClick={first?.let{onWordTap?.invoke(it,0)}},onLongClick={first?.let{onLong(it)}}))
 }
 }
}

@Composable fun AyahMenu(a:Ayah,theme:ThemeDef,surahs:List<SurahInfo>,onDismiss:()->Unit,
 onListen:()->Unit,onRepeat:()->Unit,onRange:()->Unit){
 val ctx=LocalContext.current
 var showTafsir by remember{mutableStateOf(false)}
 var showTrans by remember{mutableStateOf(false)}
 AlertDialog(onDismissRequest=onDismiss,
  containerColor=theme.card,
  title={Text("${surahs.getOrNull(a.surah-1)?.name} — الآية ${a.ayah}",color=theme.text)},
  text={Column(Modifier.verticalScroll(rememberScrollState())){
   if(showTafsir){val t=remember{QuranRepo.tafsir(ctx,"tafsir.json")[a.surah to a.ayah]}
    Text(t?:"التفسير غير مضمّن",color=theme.text)}
   else if(showTrans){val t=remember{QuranRepo.tafsir(ctx,"translation_en.json")[a.surah to a.ayah]}
    Text(t?:"الترجمة غير مضمّنة",color=theme.text)}
   else{
    listOf("نسخ" to {val cm=ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
      cm.setPrimaryClip(ClipData.newPlainText("ayah",a.text));onDismiss()},
     "مشاركة كصورة" to {shareAyahImage(ctx,a,surahs,theme);onDismiss()},
     "علامة" to {scope.launch{DAO.addBookmark(Bookmark(surah=a.surah,ayah=a.ayah))};onDismiss()},
     "المفضلة" to {scope.launch{DAO.addBookmark(Bookmark(surah=a.surah,ayah=a.ayah,favorite=true))};onDismiss()},
     "التفسير الميسر" to {showTafsir=true},
     "ترجمة المعاني" to {showTrans=true},
     "استماع" to onListen,
     "تكرار الآية" to onRepeat,
     "تكرار مقطع من هنا" to onRange,
     "حفظ (مراجعة متباعدة)" to {scope.launch{DAO.upsertSrs(SrsCard("${a.surah}:${a.ayah}",a.surah,a.ayah))};onDismiss()}
    ).forEach{(t,act)->TextButton(onClick=act,modifier=Modifier.fillMaxWidth()){Text(t,color=theme.text)}}}
  }},
  confirmButton={TextButton(onClick=onDismiss){Text("إغلاق")}})
}
fun shareAyahImage(ctx:Context,a:Ayah,surahs:List<SurahInfo>,theme:ThemeDef){
 val bmp=Bitmap.createBitmap(1080,1080,Bitmap.Config.ARGB_8888)
 val c=Canvas(bmp); c.drawColor(android.graphics.Color.parseColor("#0B0B0B"))
 val p=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=android.graphics.Color.WHITE;textSize=54f;textAlign=Paint.Align.CENTER}
 val words=a.text.split(" "); var line=""; var y=300f
 for(w in words){ if((line+" "+w).length>34){c.drawText(line,540f,y,p);y+=90f;line=w}else line=if(line.isEmpty())w else "$line $w" }
 if(line.isNotEmpty())c.drawText(line,540f,y,p)
 p.color=android.graphics.Color.parseColor("#C9A227");p.textSize=44f
 c.drawText("${surahs.getOrNull(a.surah-1)?.name} — ${a.ayah}",540f,y+130f,p)
 val f=File(ctx.cacheDir,"ayah.png"); f.outputStream().use{bmp.compress(Bitmap.CompressFormat.PNG,100,it)}
 val uri=FileProvider.getUriForFile(ctx,ctx.packageName+".provider",f)
 ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply{
  type="image/png";putExtra(Intent.EXTRA_STREAM,uri);addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)},"مشاركة آية"))
}

@Composable fun SearchScreen(nav:androidx.navigation.NavController,cfg:Cfg,theme:ThemeDef,ayahs:List<Ayah>,surahs:List<SurahInfo>){
 var q by remember{mutableStateOf("")}
 val history=cfg.s("searchHistory","").split("|").filter{it.isNotBlank()}
 val results=remember(q){
  val m=Regex("^(\\d+)[:：](\\d+)$").find(q.trim())
  if(m!=null)ayahs.filter{it.surah==m.groupValues[1].toInt()&&it.ayah==m.groupValues[2].toInt()}
  else if(q.isBlank())emptyList()
  else{val nq=Arabic.normalize(q);ayahs.filter{Arabic.normalize(it.text).contains(nq)}.take(100)} }
 Column(Modifier.fillMaxSize().padding(16.dp)){
  OutlinedTextField(q,{q=it},label={Text("ابحث بكلمة أو 2:187")},modifier=Modifier.fillMaxWidth(),
   trailingIcon={IconButton(onClick={
     if(q.isNotBlank())save("searchHistory",(listOf(q)+history).distinct().take(10).joinToString("|"))}){
     Icon(Icons.Default.Search,"حفظ البحث")}})
  if(q.isBlank()&&history.isNotEmpty()){
   Text("بحث أخير",color=Gold)
   history.forEach{h->TextButton(onClick={q=h}){Text(h,color=theme.text)}} }
  LazyColumn{items(results){a->
   Card(onClick={nav.navigate("mushaf/${a.page}")},modifier=Modifier.fillMaxWidth().padding(vertical=4.dp),
    shape=RoundedCornerShape(16.dp),colors=CardDefaults.cardColors(containerColor=theme.card)){
    Column(Modifier.padding(12.dp)){
     Text("${surahs.getOrNull(a.surah-1)?.name} ${a.ayah} — صفحة ${a.page}",color=Gold)
     val nq=Arabic.normalize(q)
     Text(buildAnnotatedString{
      a.text.split(" ").forEach{w->
       val hit=nq.isNotBlank()&&Arabic.normalize(w).contains(nq)
       withStyle(SpanStyle(color=if(hit)Gold else theme.text,fontWeight=if(hit)FontWeight.Bold else FontWeight.Normal)){append("$w ")} } },
      fontSize=20.sp) } } } }
 }
}
@Composable fun BookmarksScreen(nav:androidx.navigation.NavController,theme:ThemeDef,ayahs:List<Ayah>,surahs:List<SurahInfo>){
 val marks by DAO.bookmarks().collectAsState(initial=emptyList())
 LazyColumn(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
  item{Text("العلامات والمفضلة",style=MaterialTheme.typography.headlineSmall,color=theme.text)}
  items(marks){b->val a=ayahs.firstOrNull{it.surah==b.surah&&it.ayah==b.ayah}
   Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(16.dp),colors=CardDefaults.cardColors(containerColor=theme.card)){
    Column(Modifier.padding(12.dp)){
     Text("${surahs.getOrNull(b.surah-1)?.name} ${b.ayah}${if(b.favorite)" ★" else ""}",color=Gold)
     Text(a?.text?:"",color=theme.text,maxLines=2)
     var note by remember(b.id){mutableStateOf(b.note)}
     OutlinedTextField(note,{note=it},label={Text("ملاحظة")},modifier=Modifier.fillMaxWidth())
     Row{
      listOf(Color(0xFFC9A227),Color(0xFF4CAF50),Color(0xFFE53935),Color(0xFF2196F3)).forEachIndexed{i,c->
       Box(Modifier.size(28.dp).clip(CircleShape).background(c).clickable{
        scope.launch{DAO.delBookmark(b);DAO.addBookmark(b.copy(id=0,color=i,note=note))}});Spacer(Modifier.width(6.dp)) }
      TextButton(onClick={a?.let{nav.navigate("mushaf/${it.page}")}}){Text("اذهب")}
      TextButton(onClick={scope.launch{DAO.delBookmark(b);DAO.addBookmark(b.copy(id=0,note=note))}}){Text("حفظ الملاحظة")}
      TextButton(onClick={scope.launch{DAO.delBookmark(b)}}){Text("حذف")} } } } }
 }
}

package com.barbar.tilawa.data
import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.catch
import java.io.IOException
import org.json.JSONArray

data class Ayah(val surah:Int,val ayah:Int,val text:String,val page:Int,val juz:Int,val hizb:Int,val sajda:Boolean){
 val global get()=GLOBAL_OFFSET[surah-1]+ayah
 companion object{ val COUNTS=intArrayOf(7,286,200,176,120,165,206,75,129,109,123,111,43,52,99,128,111,110,98,135,112,78,118,64,77,227,93,88,69,60,34,30,73,54,45,83,182,88,75,85,54,53,89,59,37,35,38,29,18,45,60,49,62,55,78,96,29,22,24,13,14,11,11,18,12,30,52,52,44,28,28,20,56,40,31,50,40,46,42,29,19,36,25,22,17,19,26,30,20,15,21,11,8,8,19,5,8,8,11,11,8,3,9,5,4,7,3,6,3,5,4,5,6)
  val GLOBAL_OFFSET=IntArray(114).also{var s=0;for(i in 0..113){it[i]=s;s+=COUNTS[i]}} } }
data class SurahInfo(val number:Int,val name:String,val english:String,val ayahs:Int,val page:Int,val type:String)
data class Reciter(val name:String,val riwaya:String,val urlTemplate:String){
 fun url(a:Ayah)=urlTemplate.replace("{global}",a.global.toString())
  .replace("{surah}","%03d".format(a.surah)).replace("{ayah}","%03d".format(a.ayah)) }
object QuranRepo{
 private var cache=mutableMapOf<String,List<Ayah>>()
 @Volatile var lastError:String?=null; private set
 fun load(ctx:Context,riwaya:String):List<Ayah>?{
  cache[riwaya]?.let{return it}
  return try{ val safe=if(riwaya=="hafs")"hafs" else "warsh"
   val txt=ctx.applicationContext.assets.open("quran/$safe.json").use{it.readBytes().toString(Charsets.UTF_8)}
   val arr=JSONArray(txt); require(arr.length()==6236){"عدد الآيات ${arr.length()} وليس 6236"}
   val out=ArrayList<Ayah>(arr.length())
   for(i in 0 until arr.length()){val o=arr.getJSONObject(i)
    out.add(Ayah(o.getInt("surah"),o.getInt("ayah"),o.getString("text"),o.getInt("page"),o.getInt("juz"),o.optInt("hizb",1),o.optBoolean("sajda",false)))}
   lastError=null; cache[safe]=out; out }catch(e:Exception){lastError=e.javaClass.simpleName+": "+(e.message?:"");null} }
 fun surahs(ctx:Context):List<SurahInfo>{ return try{
   val arr=JSONArray(ctx.assets.open("quran/surahs.json").bufferedReader().readText())
   (0 until arr.length()).map{val a=arr.getJSONArray(it)
    SurahInfo(a.getString(0).toInt(),a.getString(1),a.getString(2),a.getString(3).toInt(),a.getString(4).toInt(),a.getString(5))}}
  catch(e:Exception){emptyList()} }
 fun reciters(ctx:Context):List<Reciter>{ return try{
   val arr=JSONArray(ctx.assets.open("audio/reciters.json").bufferedReader().readText())
   (0 until arr.length()).map{val o=arr.getJSONObject(it);Reciter(o.getString("name"),o.getString("riwaya"),o.optString("urlTemplate",""))}}
  catch(e:Exception){emptyList()} }
 fun tafsir(ctx:Context,file:String):Map<Pair<Int,Int>,String>{ return try{
   val arr=JSONArray(ctx.assets.open("tafsir/$file").bufferedReader().readText())
   (0 until arr.length()).associate{val a=arr.getJSONArray(it);(a.getString(0).toInt() to a.getString(1).toInt()) to a.getString(2)}}
  catch(e:Exception){emptyMap()} }
}
@Entity(tableName="bookmarks") data class Bookmark(@PrimaryKey(autoGenerate=true)val id:Long=0,val surah:Int,val ayah:Int,val color:Int=0,val note:String="",val favorite:Boolean=false,val created:Long=System.currentTimeMillis())
@Entity(tableName="errors") data class RecError(@PrimaryKey(autoGenerate=true)val id:Long=0,val surah:Int,val ayah:Int,val word:String,val type:String,val date:Long=System.currentTimeMillis())
@Entity(tableName="srs") data class SrsCard(@PrimaryKey val key:String,val surah:Int,val ayah:Int,val ease:Double=2.5,val interval:Int=1,val reps:Int=0,val due:Long=System.currentTimeMillis())
@Entity(tableName="stats") data class DayStat(@PrimaryKey val day:String,val words:Int=0,val minutes:Int=0,val memorized:Int=0)
@Dao interface TilawaDao{
 @Query("SELECT * FROM bookmarks ORDER BY created DESC") fun bookmarks():Flow<List<Bookmark>>
 @Insert suspend fun addBookmark(b:Bookmark); @Delete suspend fun delBookmark(b:Bookmark)
 @Insert suspend fun addError(e:RecError)
 @Query("SELECT * FROM errors ORDER BY date DESC LIMIT 500") fun errors():Flow<List<RecError>>
 @Query("SELECT surah,ayah,COUNT(*) c FROM errors GROUP BY surah,ayah ORDER BY c DESC LIMIT 50") fun weakest():Flow<List<WeakRow>>
 @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun upsertSrs(c:SrsCard)
 @Query("SELECT * FROM srs WHERE due<=:now ORDER BY due") fun dueSrs(now:Long):Flow<List<SrsCard>>
 @Query("SELECT COUNT(*) FROM srs") fun srsCount():Flow<Int>
 @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun upsertStat(s:DayStat)
 @Query("SELECT * FROM stats ORDER BY day DESC LIMIT 30") fun stats():Flow<List<DayStat>>
 @Query("SELECT * FROM stats WHERE day=:d") suspend fun stat(d:String):DayStat?
}
data class WeakRow(val surah:Int,val ayah:Int,val c:Int)
@Database(entities=[Bookmark::class,RecError::class,SrsCard::class,DayStat::class],version=1,exportSchema=false)
abstract class TilawaDb:RoomDatabase(){ abstract fun dao():TilawaDao
 companion object{ @Volatile private var I:TilawaDb?=null
  fun get(ctx:Context)=I?:synchronized(this){I?:Room.databaseBuilder(ctx,TilawaDb::class.java,"tilawa.db").build().also{I=it}} } }
val Context.ds by preferencesDataStore("settings")
class Prefs private constructor(ctx:Context){
 private val appCtx=ctx.applicationContext
 val flow=appCtx.ds.data.catch{ if(it is IOException) emit(emptyPreferences()) else throw it }
 companion object{ @Volatile private var I:Prefs?=null
  fun get(ctx:Context)=I?:synchronized(this){I?:Prefs(ctx).also{I=it}} }
 suspend fun set(k:String,v:String){appCtx.ds.edit{it[stringPreferencesKey(k)]=v}}
 suspend fun setInt(k:String,v:Int){appCtx.ds.edit{it[intPreferencesKey(k)]=v}}
 suspend fun setFloat(k:String,v:Float){appCtx.ds.edit{it[floatPreferencesKey(k)]=v}}
 suspend fun setBool(k:String,v:Boolean){appCtx.ds.edit{it[booleanPreferencesKey(k)]=v}}
 fun str(k:String,def:String):Flow<String> = flow.map{it[stringPreferencesKey(k)]?:def}
}

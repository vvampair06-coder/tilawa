package com.barbar.tilawa.audio
import android.content.Intent
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.*
class AudioService:MediaSessionService(){
 private var session:MediaSession?=null; lateinit var player:ExoPlayer
 override fun onCreate(){super.onCreate()
  player=ExoPlayer.Builder(this).setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),true).build()
  session=MediaSession.Builder(this,player).build()}
 override fun onGetSession(info:MediaSession.ControllerInfo)=session
 override fun onDestroy(){session?.run{player.release();release()};super.onDestroy()}
}
object AudioCtl{
 var player:ExoPlayer?=null; var currentKey=""; var repeatLeft=0; var rangeEnd:Int=Int.MAX_VALUE
 var onAyah:((Int)->Unit)?=null; var sleepAt:Long=0
 fun ensure(ctx:android.content.Context):ExoPlayer{
  if(player==null){ player=ExoPlayer.Builder(ctx.applicationContext).build()
   player!!.addListener(object:Player.Listener{
    override fun onMediaItemTransition(item:MediaItem?,reason:Int){
     val idx=player!!.currentMediaItemIndex; onAyah?.invoke(idx)
     if(idx>=rangeEnd){ if(repeatLeft>0){repeatLeft--;player!!.seekTo(0,0);player!!.play()} else player!!.pause() } }
   }) }
  return player!! }
 fun playUrls(ctx:android.content.Context,urls:List<String>,start:Int=0,speed:Float=1f,repeat:Int=0,end:Int=Int.MAX_VALUE){
  val p=ensure(ctx); repeatLeft=repeat; rangeEnd=end
  p.setMediaItems(urls.map{MediaItem.fromUri(it)},start,0); p.setPlaybackSpeed(speed); p.prepare(); p.play() }
 fun pause(){player?.pause()}; fun resume(){player?.play()}; fun stop(){player?.stop()}
 fun setSpeed(s:Float){player?.setPlaybackSpeed(s)}
}

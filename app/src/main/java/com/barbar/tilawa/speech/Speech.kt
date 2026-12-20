package com.barbar.tilawa.speech
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.*
interface SpeechEngine{
 fun start(onPartial:(List<String>,Float)->Unit,onFinal:(List<String>,Float)->Unit,onError:(String)->Unit)
 fun stop()
}
/** Default engine: Android SpeechRecognizer, offline preferred. Replaceable by Vosk/Whisper later. */
class AndroidSpeechEngine(private val ctx:Context):SpeechEngine{
 private var rec:SpeechRecognizer?=null
 override fun start(onPartial:(List<String>,Float)->Unit,onFinal:(List<String>,Float)->Unit,onError:(String)->Unit){
  if(!SpeechRecognizer.isRecognitionAvailable(ctx)){onError("التعرف على الصوت غير متاح في هذا الهاتف");return}
  rec?.destroy(); rec=SpeechRecognizer.createSpeechRecognizer(ctx)
  rec!!.setRecognitionListener(object:RecognitionListener{
   override fun onResults(b:Bundle?){val t=b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?:""
    val conf=b?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)?.firstOrNull()?:0.8f
    onFinal(t.split(" ").filter{it.isNotBlank()},conf)}
   override fun onPartialResults(b:Bundle?){val t=b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?:""
    onPartial(t.split(" ").filter{it.isNotBlank()},0.8f)}
   override fun onError(e:Int){onError(when(e){
    SpeechRecognizer.ERROR_NO_MATCH,SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
    SpeechRecognizer.ERROR_RECOGNIZER_BUSY,SpeechRecognizer.ERROR_CLIENT->"RESTART"
    SpeechRecognizer.ERROR_NETWORK,SpeechRecognizer.ERROR_NETWORK_TIMEOUT->"تحقق من الاتصال أو نزّل حزمة العربية للتعرف على الصوت"
    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS->"يلزم إذن الميكروفون"
    else->"خطأ في التعرف على الصوت ($e)"})}
   override fun onReadyForSpeech(p:Bundle?){};override fun onBeginningOfSpeech(){};override fun onRmsChanged(v:Float){}
   override fun onBufferReceived(b:ByteArray?){};override fun onEndOfSpeech(){};override fun onEvent(t:Int,p:Bundle?){} })
  val i=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply{
   putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
   putExtra(RecognizerIntent.EXTRA_LANGUAGE,"ar-SA"); putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true)
   // Free-form continuous following: do not force offline (many phones have no Arabic offline pack).
   putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,1) }
  rec!!.startListening(i) }
 override fun stop(){rec?.stopListening();rec?.destroy();rec=null}
}

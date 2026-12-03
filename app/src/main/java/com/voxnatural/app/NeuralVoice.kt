package com.voxnatural.app
import android.content.Context
import com.k2fsa.sherpa.onnx.*
import java.io.File

internal const val DIRECT_ASSET_LAB_PACKAGE="com.voxnatural.app.assetlab"
internal const val INTEGRAL_PACKAGE="com.voxnatural.app.integral"

internal fun preferBundledModel(packageName:String,extractionReady:Boolean):Boolean = !USES_ESPEAK_DATA &&
 (packageName==DIRECT_ASSET_LAB_PACKAGE || (packageName==INTEGRAL_PACKAGE && !extractionReady))

internal class NeuralVoice(
 context:Context, private val sid:Int, pocketMode:PocketMode=PocketMode.ORIGINAL,
 private val narration:NarrationProfile=NarrationProfile.NEUTRAL
):NeuralSynthesis {
 companion object {
  fun loadReference(context:Context):Pair<FloatArray,Int>{
   val custom=File(context.filesDir,"pocket-reference.wav")
   if(custom.isFile)return PocketReference.read(custom)
   return context.assets.open("pocket/reference.wav").use(PocketReference::read)
  }
 }
 private val appContext=context.applicationContext
 private val pocket=sid==300
 private val defaultReference by lazy { loadReference(appContext) }
 private val piper=sid==100
 private val supertonic=sid in 200..209
 private val asset=if(pocket)"pocket" else if(supertonic)"supertonic" else if(piper)"piper" else "kokoro"
 private val usesExternalPhonemes=!USES_ESPEAK_DATA && (piper || (!pocket && !supertonic))
 private val suffix=when{usesExternalPhonemes->"-unam-v1";pocket->"-v2";else->"-v1"}
 private val dir=File(context.filesDir,asset+suffix)
 private val directAssets=preferBundledModel(context.packageName,File(dir,"ready").isFile)
 private fun modelPath(name:String)=if(directAssets) "$asset/$name" else File(dir,name).path
 private val phonemizer by lazy { ModelPhonemizer {
  if(directAssets) appContext.assets.open(modelPath("tokens.txt")).bufferedReader()
  else File(dir,"tokens.txt").bufferedReader()
 } }
 private val espeakDataDir get()=if(USES_ESPEAK_DATA)File(dir,"espeak-ng-data").path else ""
 private val tts:OfflineTts
 init {
  synchronized(NeuralVoice::class.java) {
   if(!directAssets && !File(dir,"ready").isFile){
    val staged=File(dir.parentFile,dir.name+".staging")
    check(staged.deleteRecursively()) { "No se pudo limpiar la instalación incompleta del motor" }
    // Only replace incomplete app-owned installations. A ready directory is immutable.
    check(dir.deleteRecursively()) { "No se pudo retirar la instalación incompleta del motor" }
    StorageInventory.requireExtractionSpace(appContext,asset)
    fun copy(assetPath:String,dest:File) {
     val children=context.assets.list(assetPath).orEmpty()
     if(children.isNotEmpty()) {
      dest.mkdirs()
      children.forEach { copy("$assetPath/$it",File(dest,it)) }
     } else context.assets.open(assetPath).use { input -> dest.outputStream().use { input.copyTo(it) } }
    }
    try {
     copy(asset,staged)
     File(staged,"ready").writeText("1")
     check(staged.renameTo(dir)) { "No se pudo instalar el motor" }
    } finally { staged.deleteRecursively() }
   }
  }
  val config=if(pocket) OfflineTtsConfig(model=OfflineTtsModelConfig(pocket=OfflineTtsPocketModelConfig(lmFlow=modelPath("lm_flow.int8.onnx"),lmMain=modelPath("lm_main.int8.onnx"),encoder=modelPath("encoder.onnx"),decoder=modelPath("decoder.int8.onnx"),textConditioner=modelPath("text_conditioner.onnx"),vocabJson=modelPath("vocab.json"),tokenScoresJson=modelPath("token_scores.json")),numThreads=pocketMode.threads,provider="cpu"),maxNumSentences=1) else if(supertonic) OfflineTtsConfig(model=OfflineTtsModelConfig(supertonic=OfflineTtsSupertonicModelConfig(
   durationPredictor=modelPath("duration_predictor.int8.onnx"),
   textEncoder=modelPath("text_encoder.int8.onnx"),
   vectorEstimator=modelPath("vector_estimator.int8.onnx"),
   vocoder=modelPath("vocoder.int8.onnx"),
   ttsJson=modelPath("tts.json"),
   unicodeIndexer=modelPath("unicode_indexer.bin"),
   voiceStyle=modelPath("voice.bin")),numThreads=4,provider="cpu"),maxNumSentences=1) else if(piper) OfflineTtsConfig(model=OfflineTtsModelConfig(vits=OfflineTtsVitsModelConfig(model=modelPath("model.onnx"),tokens=modelPath("tokens.txt"),dataDir=espeakDataDir),numThreads=4,provider="cpu"),maxNumSentences=1) else OfflineTtsConfig(model=OfflineTtsModelConfig(
   kokoro=OfflineTtsKokoroModelConfig(model=modelPath("model.onnx"),voices=modelPath("voices.bin"),tokens=modelPath("tokens.txt"),dataDir=espeakDataDir,lang="es"),numThreads=4,provider="cpu"),maxNumSentences=1)
  tts=OfflineTts(assetManager=appContext.assets.takeIf { directAssets },config=config)
  if(!pocket && !piper && (if(supertonic)sid-200 else sid) !in 0 until tts.numSpeakers()){tts.release();error("Voz no disponible en el modelo")}
 }
 fun generate(text:String,out:File,referenceAudio:FloatArray?=null,referenceSampleRate:Int=0) =
  generateSegment(text,out,referenceAudio,referenceSampleRate,sid,DeliveryCue.NEUTRAL)

 override fun generateSegment(text:String,out:File,referenceAudio:FloatArray?,referenceSampleRate:Int,
  speaker:Int,cue:DeliveryCue,retake:RetakeCadence,checkActive:()->Unit) {
  require(compatibleSpeaker(sid,speaker)) { "La voz asignada necesita el mismo motor que el narrador" }
  val speed=(narration.speed(text)*cue.rate*retake.rate).coerceIn(.88f,1.08f)
  val audio=if(pocket){val ref=if(referenceAudio!=null) Pair(referenceAudio,referenceSampleRate) else defaultReference;tts.generateWithConfig(text,GenerationConfig(referenceAudio=ref.first,referenceSampleRate=ref.second,speed=speed,numSteps=10))} else if(supertonic) tts.generateWithConfig(text,GenerationConfig(sid=speaker-200,speed=speed,numSteps=8,extra=mapOf("lang" to "es"))) else phonemizer.generate(tts,text,if(piper)0 else speaker,speed)
  checkActive()
  val samples=audio.samples
  require(samples.isNotEmpty() && audio.sampleRate in 8000..192000) { "Audio neuronal inválido" }
  // Preserve dynamics: attenuate only peaks that risk clipping, with short edge fades.
  var peak=0f
  for(sample in samples) {
   require(sample.isFinite()) { "Audio neuronal inválido" }
   peak=maxOf(peak,kotlin.math.abs(sample))
  }
  require(peak>0.0001f) { "Audio neuronal silencioso" }
  val peakLimit=0.98f
  val gain=if(peak>peakLimit)peakLimit/peak else 1f
  val fade=minOf(audio.sampleRate/200,samples.size/2)
  for(i in samples.indices){
   val edge=if(fade>0)minOf(1f,i.toFloat()/fade,(samples.lastIndex-i).toFloat()/fade) else 1f
   samples[i]*=gain*edge
  }
  require(audio.save(out.absolutePath)){"No se pudo guardar el fragmento"}
 }
 override fun close(){tts.release()}
}

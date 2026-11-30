package com.voxnatural.app
import android.app.*
import android.content.Intent
import android.os.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.withLock

class ConvertService:Service(){
 private var tts:TextToSpeech?=null
 @Volatile private var interrupted=false
 @Volatile private var pausedByUser=false
 private var lock:PowerManager.WakeLock?=null
 private lateinit var id:String
 private lateinit var job:BookConversion
 private val jobs by lazy { ConversionJobs(this) }
 private val queue by lazy { ConversionQueue(this) }
 private var drainQueue=false
 private var queuedJob=false
 @Volatile private var nightly:NightConversion?=null
 private var stoppingForConditions=false
 private var nextConditionCheck=0L
 private val handler by lazy { Handler(mainLooper) }
 private val waitForConditions=Runnable { advanceQueue() }
 private var generated = 0
 private var generationTime = 0L
 private var generatedCharacters=0L
 private val jobLock = Any()

 override fun onBind(i:Intent?)=null
 private fun checkActive() {
  check(!interrupted)
  val policy=nightly?.takeIf { queuedJob } ?: return
  val now=SystemClock.elapsedRealtime()
  if(now>=nextConditionCheck) {
   nextConditionCheck=now+1500
   if(!policy.canRun(this)) {
    stoppingForConditions=true
    error("Conversión en espera por horario, carga o temperatura")
   }
  }
 }
 private fun report(stage: ConversionStage, detail: String? = null, completed: Int? = null,
                    total: Int? = null, remaining: Long? = null) {
  synchronized(jobLock) {
   job=job.copy(stage=if(interrupted && stage.active) ConversionStage.STOPPING else stage,
    detail=detail, completed=completed ?: job.completed, total=total ?: job.total, remainingSeconds=remaining)
   jobs.write(id,job)
  }
 }
 private fun requestStop(paused:Boolean=false) {
  pausedByUser=paused
  interrupted=true
  report(ConversionStage.STOPPING,"Los fragmentos verificados se conservan")
 }
 override fun onTimeout(startId:Int, fgsType:Int){
  drainQueue=false
  nightly=null
  if (::id.isInitialized) {
   requestStop()
   report(ConversionStage.INTERRUPTED,"Android agotó el tiempo disponible para la conversión")
  }
  stopSelf()
 }

 override fun onStartCommand(i:Intent?,flags:Int,startId:Int):Int{
  if(i?.action==CANCEL || i?.action==PAUSE) {
   if (::id.isInitialized && ConversionJobs.activeBook==id && i.getStringExtra("id")==id) requestStop(i.action==PAUSE)
   else if (ConversionJobs.activeBook==null) stopSelf()
   return START_NOT_STICKY
  }
  if(i?.action==STOP_NIGHT) {
   nightly=null
   nightArmed=false
   drainQueue=false
   handler.removeCallbacks(waitForConditions)
   if(ConversionJobs.activeBook==null) stopSelf()
   else if(queuedJob) requestStop(true)
   return START_NOT_STICKY
  }
  if(i?.action==RUN_QUEUE || i?.action==RUN_NIGHT) {
   nightly=if(i.action==RUN_NIGHT) NightConversion.read(this) else null
   nightArmed=nightly!=null
   nextConditionCheck=0
   drainQueue=true
   if(ConversionJobs.activeBook==null) advanceQueue()
   return START_NOT_STICKY
  }
  if(ConversionJobs.activeBook!=null) return START_NOT_STICKY
  val requested=i?.getStringExtra("id")
  if(requested==null || !bookIdPattern.matches(requested)){stopSelf();return START_NOT_STICKY}
  val entry=QueuedConversion(requested,i.getIntExtra("sid",-1),PocketMode.read(i.getStringExtra("pocketMode")),
   NarrationProfile.read(i.getStringExtra("narration")),mode=ConversionMode.read(i.getStringExtra("conversionMode")))
  handler.removeCallbacks(waitForConditions)
  nightly=null
  nightArmed=false
  drainQueue=false
  if(!launch(entry,i.getIntExtra("fragment",-1),false,i.getBooleanExtra("acceptFragment",false),
    RetakeCadence.read(i.getStringExtra("retakeCadence")))) stopSelf()
  return START_NOT_STICKY
 }

 private fun advanceQueue() {
  handler.removeCallbacks(waitForConditions)
  if(!drainQueue || queue.entries().none { !it.paused }) { stopSelf();return }
  val policy=nightly
  if(policy!=null && !policy.canRun(this)) {
   notifyService("Cola nocturna en espera",true)
   handler.postDelayed(waitForConditions,60_000)
  } else if(!startQueued()) stopSelf()
 }

 private fun notifyService(message:String,waiting:Boolean=false) {
  val manager=getSystemService(NotificationManager::class.java)
  manager.createNotificationChannel(NotificationChannel("convert","Conversión de audio",NotificationManager.IMPORTANCE_LOW))
  val notification=Notification.Builder(this,"convert").setContentTitle("VoxNatural AI")
   .setContentText(message).setSmallIcon(android.R.drawable.ic_media_play)
  if(waiting) {
   val stop=PendingIntent.getService(this,0,Intent(this,ConvertService::class.java).setAction(STOP_NIGHT),PendingIntent.FLAG_IMMUTABLE)
   notification.addAction(Notification.Action.Builder(null,"Desactivar",stop).build())
  }
  startForeground(1,notification.build())
 }

 private fun startQueued():Boolean {
  for(entry in queue.entries()) {
   if(entry.paused) continue
   if(launch(entry,-1,true)) return true
   queue.setPaused(entry.book,true)
  }
  return false
 }

 private fun launch(entry:QueuedConversion,fragment:Int,fromQueue:Boolean,acceptFragment:Boolean=false,
  retake:RetakeCadence=RetakeCadence.ORIGINAL):Boolean {
  val folder=File(filesDir,"library/${entry.book}")
  if(!bookIdPattern.matches(entry.book) || !File(folder,"text").isFile) return false
  interrupted=false
  pausedByUser=false
  stoppingForConditions=false
  nextConditionCheck=0
  generated=0
  generationTime=0
  generatedCharacters=0
  queuedJob=fromQueue
  id=entry.book
  ConversionJobs.activeBook=id
  val sid=entry.voice
  job=BookConversion(sid,ConversionStage.STARTING,0,0,System.currentTimeMillis(),null,null,fragment,
   entry.pocket,entry.narration,entry.mode,retake)
  report(ConversionStage.STARTING)
  notifyService("Convirtiendo documento")
  lock=getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"VoxNatural:convert").apply{acquire(6*60*60*1000L)}
  if(sid>=0) Thread { runConversion { synthesisLock.withLock { checkActive()
   RecordingReplacement.restore(folder)
   if(fragment>=0) reviewFragment(folder,sid,fragment,acceptFragment)
   else convertNeural(folder,sid) } } }.start()
  else tts=TextToSpeech(this){status->
   if(status!=TextToSpeech.SUCCESS) runConversion { error("Motor local de Android no disponible") }
   else Thread{runConversion { synthesisLock.withLock { checkActive(); convert(folder) } }}.start()
  }
  return true
 }
 private fun runConversion(convert: () -> Unit) {
  try { convert() }
  catch(e:Exception) {
   if(interrupted) report(if(pausedByUser) ConversionStage.PAUSED else ConversionStage.INTERRUPTED, "Los fragmentos verificados se conservan")
   else if(stoppingForConditions) report(ConversionStage.PAUSED,e.message)
   else report(ConversionStage.ERROR, e.message ?: "Error de conversión")
  } catch(e:LinkageError) {
   report(ConversionStage.ERROR,"No se pudo cargar la biblioteca del motor")
  } finally {
   synchronized(jobLock) {
    if(job.stage.active) report(ConversionStage.INTERRUPTED)
   }
   Handler(mainLooper).post {
    val completed=job.stage==ConversionStage.DONE
    ConversionJobs.activeBook=null
    if(queuedJob) {
     if(completed) queue.remove(id)
     else if(!stoppingForConditions) queue.setPaused(id,true)
    }
    tts?.shutdown()
    tts=null
    if(lock?.isHeld==true) lock?.release()
    lock=null
    advanceQueue()
   }
  }
 }
 private fun progress(completed:Int,total:Int,started:Long?=null,characters:Int=0,remainingCharacters:Long=0) {
  if(started!=null) {
   generated++
   generatedCharacters+=characters
   generationTime+=SystemClock.elapsedRealtime()-started
  }
  val estimate=if(generated>=2 && generatedCharacters>0 && completed<total && remainingCharacters>0)
   kotlin.math.ceil(generationTime.toDouble()*remainingCharacters/generatedCharacters/1000).toLong() else null
  report(ConversionStage.GENERATING,completed=completed,total=total,remaining=estimate)
 }
 private fun remainingCharacters(chunks:List<String>):LongArray {
  val remaining=LongArray(chunks.size+1)
  for(index in chunks.indices.reversed()) remaining[index]=remaining[index+1]+chunks[index].length
  return remaining
 }
 private fun finishAudio(folder:File,sid:Int){
  val wav=File(folder,"audio-$sid.wav")
  val mp3=File(folder,"audio-$sid.mp3")
  checkActive()
  report(ConversionStage.ENCODING)
  val detail=try { Mp3Encoder.encode(wav,mp3); null }
  catch(e:Exception) { "WAV listo; no se pudo actualizar el MP3: "+e.message }
  report(ConversionStage.DONE,detail)
 }
 private fun convert(folder:File){
   val engine=tts?:error("Motor no disponible")
   val v=engine.voices.filter{it.locale.language=="es" && !it.isNetworkConnectionRequired}.maxByOrNull{it.quality}?:error("Instala una voz española sin conexión en Ajustes de síntesis de voz")
   require(engine.setVoice(v)==TextToSpeech.SUCCESS){"No se pudo seleccionar la voz"}
   val text=Pronunciation(this).apply(File(folder,"text").readText(),folder.name)
   val chunks=mutableListOf<String>()
   var pos=0
   val limit=minOf(3000,TextToSpeech.getMaxSpeechInputLength())
   while(pos<text.length){
    var end=minOf(pos+limit,text.length)
    if(end<text.length){val cut=text.lastIndexOf(' ',end);if(cut>pos)end=cut}
    if(end<text.length && Character.isHighSurrogate(text[end-1]))end--
    chunks.add(text.substring(pos,end));pos=end
   }
   val parts=File(folder,"parts").apply{mkdirs()}
   val signature=File(parts,"signature")
   val key=v.name+"|"+java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it.toInt() and 255)}+"|"+limit
   if(!signature.isFile || signature.readText()!=key){parts.listFiles()?.forEach{it.delete()};signature.writeText(key)}
   val remaining=remainingCharacters(chunks)
   progress(0,chunks.size)
   for((index,chunk) in chunks.withIndex()){
    checkActive()
    val file=File(parts,index.toString()+".wav")
    val completed=File(parts,index.toString()+".done")
    if(completed.isFile && validNeuralWav(file)){progress(index+1,chunks.size,remainingCharacters=remaining[index+1]);continue}
    val started=SystemClock.elapsedRealtime()
    completed.delete()
    file.delete()
    val latch=CountDownLatch(1);var ok=false
    engine.setOnUtteranceProgressListener(object:UtteranceProgressListener(){
     override fun onStart(id:String?){}
     override fun onDone(id:String?){ok=true;latch.countDown()}
     override fun onError(id:String?){latch.countDown()}
    })
    require(engine.synthesizeToFile(chunk,Bundle(),file,index.toString())==TextToSpeech.SUCCESS){"No se pudo iniciar síntesis"}
    require(latch.await(10,TimeUnit.MINUTES)&&ok && file.length()>44){"Error de síntesis"}
    completed.writeText("ok")
    progress(index+1,chunks.size,started,chunk.length,remaining[index+1])
   }
   checkActive()
   report(ConversionStage.JOINING)
   merge(chunks.indices.map{File(parts,it.toString()+".wav")},File(folder,"audio--1.wav"))
   finishAudio(folder,-1)
   if(!interrupted) parts.deleteRecursively()
 }
 private fun convertNeural(folder:File,sid:Int){
   val source=readCleanup(folder) ?: File(folder,"text").readText()
   val pronunciation=Pronunciation(this)
   val index=preparedChapters(folder)
   val assignments=NarrativeCasting(this).read(folder.name,sid)
   val plan=planContextualNarration(source,index,{ pronunciation.apply(it,folder.name) },job.mode,job.narration,sid,assignments)
   val (chunks,pauses,chapters)=plan.document
   val fragments=chunks.indices.map { PlannedFragment(chunks[it],plan.speakers[it],plan.cues[it]) }
   val text=pronunciation.apply(source,folder.name)
   val reference=if(sid==300) NeuralVoice.loadReference(this) else null
   val profile=job.narration
   val mode=if(sid==300) job.pocketMode else PocketMode.ORIGINAL
   val narrationPauses=profile.pauses(chunks,pauses)
   val identity=if(profile==NarrationProfile.NEUTRAL && mode==PocketMode.ORIGINAL) text
    else "${profile.name}:${mode.name}\u0000$text"
   val indexedIdentity=if(index.isEmpty()) identity else
    "chapter-spine-v1:" + index.joinToString(",") { it.offset.toString() } + "\u0000" + identity
   val generation=generationFingerprint(sid,profile,mode,reference)
   val base=neuralParts(folder,sid)
   val planIdentity=if(job.mode==ConversionMode.COMPATIBLE) indexedIdentity
    else jsonPlan(fragments).toString()+"\u0000"+job.mode.name+"\u0000"+indexedIdentity
   val originalKey=ConversionIdentity.key(planIdentity,reference)
   val originalCheckpoint=checkpointFor(base,originalKey)
   val oldPlan=File(originalCheckpoint,"chunks.json").takeIf(File::isFile)?.let(::readFragmentTexts)
   val key=if(oldPlan!=null && oldPlan!=chunks)
    ConversionIdentity.key("segments-v2\u0000"+planIdentity,reference) else originalKey
   val parts=checkpointFor(base,key).apply{mkdirs()}
   val sourceCheckpoints=listOf(latestNeuralParts(folder,sid),completedNeuralParts(folder,sid)).distinct()
    .filter { it!=parts && File(it,"generation").takeIf(File::isFile)?.readText()==generation }
    .map { checkpoint -> checkpoint to readPlannedFragments(checkpoint,sid).orEmpty()
     .withIndex().groupBy({ it.value },{ it.index }) }
   File(parts,"generation").writeText(generation)
   val signature=File(parts,"signature")
   if(!signature.isFile || signature.readText()!=key) signature.writeText(key)
   File(parts,"chunks.json").writeText(org.json.JSONArray(chunks).toString())
   writePlan(parts,fragments,job.copy(pocketMode=mode))
   File(parts,"chapters.json").writeText(org.json.JSONObject(chapters.mapKeys { it.key.toString() }).toString())
   val adaptiveMarker=File(parts,ADAPTIVE_PAUSE_MARKER)
   if(!File(parts,"progressive-pauses").isFile && job.mode!=ConversionMode.COMPATIBLE &&
      profile!=NarrationProfile.MEDICAL && profile!=NarrationProfile.ACADEMIC) atomicText(adaptiveMarker,"1")
   val pauseFile=File(parts,"progressive-pauses.tmp")
   pauseFile.writeText(narrationPauses.joinToString("\n"))
   require(pauseFile.renameTo(File(parts,"progressive-pauses")))
   val count=File(parts,"progressive-count.tmp")
   count.writeText(chunks.size.toString())
   require(count.renameTo(File(parts,"progressive-count")))
   atomicText(File(folder,"parts-index-$sid"),parts.name)
   var engine:NeuralSynthesis?=null
   val remaining=remainingCharacters(chunks)
   try {
    progress(0,chunks.size)
    for((index,chunk) in chunks.withIndex()){
     checkActive()
     val f=File(parts,"$index.wav")
     val done=File(parts,"$index.done")
     val available=reusableFragment(f,done) || sourceCheckpoints.any { (checkpoint,lookup) ->
      lookup[fragments[index]].orEmpty().any { cached ->
       reuseFragment(File(checkpoint,"$cached.wav"),File(checkpoint,"$cached.done"),f,done)
      }
     }
     if(available) { progress(index+1,chunks.size,remainingCharacters=remaining[index+1]);continue }
     val voice=engine ?: openNeuralVoice(this,sid,mode,profile).also { engine=it }
     val started=SystemClock.elapsedRealtime()
     val staged=File(parts,"$index.wav.tmp")
     try {
      voice.generateSegment(chunk,staged,reference?.first,reference?.second?:0,plan.speakers[index],plan.cues[index])
      checkActive()
      publishFragment(staged,f,done)
      progress(index+1,chunks.size,started,chunk.length,remaining[index+1])
     } finally { staged.delete() }
    }
   } finally { engine?.close() }
   checkActive()
   report(ConversionStage.JOINING)
   val generated=chunks.indices.map { File(parts,"$it.wav") }
   merge(generated,File(folder,"audio-"+sid+".wav"),effectivePauses(generated,narrationPauses,adaptiveMarker.isFile))
   File(folder,"completed-index-$sid").writeText(parts.name)
   finishAudio(folder,sid)
 }

 private fun reviewFragment(folder:File,sid:Int,index:Int,accept:Boolean) {
  val wav=File(folder,"audio-$sid.wav")
  val mp3=File(folder,"audio-$sid.mp3")
  val parts=completedNeuralParts(folder,sid)
  require(validNeuralWav(wav)) { "Se necesita una grabación WAV completa" }
  val fragments=readPlannedFragments(parts,sid) ?: error("No se encontraron los fragmentos originales")
  require(index in fragments.indices)
  val review=FragmentReview.at(parts,index)
  if(accept) {
   require(review.verify()) { "La propuesta cambió. Genera otra muestra" }
   applyFragment(folder,parts,fragments.size,review,wav,mp3)
   review.discard()
   report(ConversionStage.DONE,completed=fragments.size,total=fragments.size)
   return
  }
  val reference=if(sid==300) NeuralVoice.loadReference(this) else null
  val known=File(parts,"generation").takeIf(File::isFile)?.readText()
  val saved=readPlan(parts,sid)
  val combinations=if(saved!=null) listOf(saved.profile to saved.pocket)
   else NarrationProfile.entries.flatMap { profile ->
    (if(sid==300) PocketMode.entries else listOf(PocketMode.ORIGINAL)).map { profile to it }
   }
  val settings=combinations.firstOrNull { (profile,pocket) -> generationFingerprint(sid,profile,pocket,reference)==known }
   ?: error("La configuración original no está disponible. Se conserva la grabación existente")
  val fragment=fragments[index]
  val temporary=File.createTempFile("regeneration-",".wav",parts)
  try {
   report(ConversionStage.GENERATING,completed=0,total=1)
   openNeuralVoice(this,sid,settings.second,settings.first).use {
    it.generateSegment(fragment.text,temporary,reference?.first,reference?.second ?: 0,fragment.speaker,fragment.cue,
     job.retake)
   }
   checkActive()
   review.publish(temporary)
   report(ConversionStage.REVIEW,detail=job.retake.label,completed=1,total=1)
  } finally { temporary.delete() }
 }

 private fun applyFragment(folder:File,parts:File,total:Int,review:FragmentReview,wav:File,mp3:File) {
  val pauses=File(parts,"progressive-pauses").readLines().map(String::toInt)
  require(pauses.size==total && pauses.all { it in 0..10_000 }) { "Las pausas originales no están disponibles" }
  val oldLength=requireNotNull(neuralWavDuration(review.original))
  val newLength=requireNotNull(neuralWavDuration(review.candidate))
  val original=(0 until total).map { index ->
   checkActive()
   val file=File(parts,"$index.wav")
   require(reusableFragment(file,File(parts,"$index.done"))) { "Hay fragmentos incompletos en la grabación" }
   file
  }
  val source=original.mapIndexed { index,file -> if(index==review.index) review.candidate else file }
  val adaptive=File(parts,ADAPTIVE_PAUSE_MARKER).isFile
  val previousPauses=effectivePauses(original,pauses,adaptive)
  val updatedPauses=effectivePauses(source,pauses,adaptive)
  val streamStart=original.take(review.index).sumOf { requireNotNull(neuralWavDuration(it)).toLong() }
  val prefix=streamStart+previousPauses.take(review.index).sumOf(Int::toLong)
  require(prefix<=Int.MAX_VALUE)
  val preceding=review.index-1
  val oldBefore=previousPauses.getOrElse(preceding) { 0 }
  val newBefore=updatedPauses.getOrElse(preceding) { 0 }
  val oldAfter=if(review.index<original.lastIndex) previousPauses[review.index] else 0
  val newAfter=if(review.index<original.lastIndex) updatedPauses[review.index] else 0
  val staged=RecordingReplacement.stage(folder)
  try {
   val updatedWav=File(staged,"new.wav")
   val updatedMp3=File(staged,"new.mp3")
   report(ConversionStage.JOINING)
   merge(source,updatedWav,updatedPauses)
   report(ConversionStage.ENCODING)
   Mp3Encoder.encode(updatedWav,updatedMp3)
   val newPart=File(staged,"new-part.wav")
   review.candidate.copyTo(newPart)
   val checksum=File(staged,"new-part.done").apply { writeText(fragmentDigest(newPart)) }
   require(review.verify())
   checkActive()
   RecordingReplacement.publish(folder,staged,listOf(
    updatedWav to wav,updatedMp3 to mp3,newPart to review.original,checksum to File(parts,"${review.index}.done")
   ))
   val preferences=getSharedPreferences(PLAYBACK_PREFS,MODE_PRIVATE)
   val editor=preferences.edit()
   fun adjusted(position:Int)=remapRetakePosition(position,prefix.toInt(),oldLength,newLength,oldBefore,newBefore,oldAfter,newAfter)
   for(file in listOf(wav,mp3)) {
    val position=PlaybackService.positionKey(file)
    if(preferences.contains(position)) editor.putInt(position,adjusted(preferences.getInt(position,0)))
    val key="audioMarks:${file.absolutePath}"
    preferences.getStringSet(key,null)?.let { marks ->
     editor.putStringSet(key,marks.map { value -> value.toIntOrNull()?.let(::adjusted)?.toString() ?: value }.toSet())
    }
   }
   val progressive="progressive:${folder.name}:${parts.name}"
   if(preferences.contains("$progressive:merged")) editor.putInt("$progressive:merged",
    adjusted(preferences.getInt("$progressive:merged",0)))
   if(preferences.contains(progressive)) {
    editor.putInt(progressive,remapFragmentPosition(preferences.getInt(progressive,0),streamStart.toInt(),oldLength,newLength))
   }
   editor.apply()
  } finally { RecordingReplacement.cleanUnpublished(staged) }
 }

 private fun merge(files:List<File>,out:File,pauses:List<Int> = emptyList()){
  val tmp=File(out.parentFile,"audio.tmp")
  var format:ByteArray?=null
  var total=0L
  val buffer=ByteArray(65536)
  RandomAccessFile(tmp,"rw").use{dst->
   dst.setLength(0);dst.write(ByteArray(44))
   for((index,f) in files.withIndex())RandomAccessFile(f,"r").use{src->
    checkActive()
    fun tag():String{val a=ByteArray(4);src.readFully(a);return String(a,Charsets.US_ASCII)}
    require(tag()=="RIFF");src.skipBytes(4);require(tag()=="WAVE")
    var found=false
    var localFormat=false
    while(src.filePointer+8<=src.length()){
     val type=tag(); val n=Integer.reverseBytes(src.readInt()).toLong() and 0xffffffffL
     val next=src.filePointer+n+(n%2)
     require(src.filePointer+n<=src.length())
     if(type=="fmt "){
      require(n>=16);val a=ByteArray(16);src.readFully(a)
      require(a[0].toInt()==1 && a[1].toInt()==0){"Formato WAV no PCM"}
      if(format==null)format=a else require(format!!.contentEquals(a)){"Formatos diferentes"};localFormat=true
     }else if(type=="data"){
      require(localFormat && n>0 && n%2==0L && total+n<=0xffffffffL-36);var left=n
      while(left>0){checkActive();val count=minOf(left,buffer.size.toLong()).toInt();src.readFully(buffer,0,count);dst.write(buffer,0,count);left-=count}
      total+=n;found=true
     };src.seek(next)
    };require(found)
    if(index<files.lastIndex && pauses.isNotEmpty()){
     val fmt=java.nio.ByteBuffer.wrap(format!!).order(java.nio.ByteOrder.LITTLE_ENDIAN)
     val rate=fmt.getInt(4);val align=fmt.getShort(12).toInt() and 65535
     require(rate in 8000..192000 && align in 1..32)
     val count=(rate.toLong()*pauses[index]/1000*align).toInt()
     require(total+count<=0xffffffffL-36);dst.write(ByteArray(count));total+=count
    }
   }
   require(total<=0xffffffffL-36)
   dst.seek(0);dst.writeBytes("RIFF");dst.writeInt(Integer.reverseBytes((total+36).toInt()));dst.writeBytes("WAVEfmt ");dst.writeInt(Integer.reverseBytes(16));dst.write(format!!);dst.writeBytes("data");dst.writeInt(Integer.reverseBytes(total.toInt()))
  }
  checkActive()
  require(tmp.renameTo(out)){"No se pudo guardar WAV"}
 }
 companion object {
  internal const val CANCEL = "com.voxnatural.app.conversion.CANCEL"
  @Volatile internal var nightArmed=false
   private set
  internal const val RUN_NIGHT = "com.voxnatural.app.conversion.RUN_NIGHT"
  internal const val STOP_NIGHT = "com.voxnatural.app.conversion.STOP_NIGHT"
  internal const val RUN_QUEUE = "com.voxnatural.app.conversion.RUN_QUEUE"
  internal const val PAUSE = "com.voxnatural.app.conversion.PAUSE"
 }
 override fun onDestroy() {
  interrupted=true
  drainQueue=false
  nightArmed=false
  handler.removeCallbacks(waitForConditions)
  tts?.shutdown()
  if(lock?.isHeld==true) lock?.release()
  super.onDestroy()
 }
}

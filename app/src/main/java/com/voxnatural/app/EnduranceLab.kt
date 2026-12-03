package com.voxnatural.app

import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.SystemClock
import android.util.AtomicFile
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal const val ENDURANCE_VOICE = 100
internal const val ENDURANCE_EXPORT_REQUEST = 16

internal enum class EnduranceCase(val minutes:Int) {
 ONE(1), FIVE(5), FIFTEEN(15), THIRTY(30), SIXTY(60);

 val id get()="00000000-0000-4000-8000-${minutes.toString().padStart(12,'0')}"
 fun folder(context:Context)=File(context.filesDir,"endurance-v1/$id")
 fun prepare(context:Context) {
  val folder=folder(context)
  val text=File(folder,"text")
  if(text.isFile) return
  val storage=StorageInventory.read(context)
  val reserve=minutes*8_000_000L+64_000_000
  require(reserve<storage.free && reserve<MAX_INSTALLED_BYTES-storage.required) {
   "No hay espacio suficiente para el audio y los fragmentos de esta prueba"
  }
  check(folder.mkdirs() || folder.isDirectory)
  atomicText(text,buildEnduranceText(minutes))
 }

 companion object {
  fun find(id:String?)=entries.find { it.id==id }
 }
}

private val enduranceParagraphs=listOf(
 "Al otro lado de la ventana, una luz se apagó antes de que terminara de llover. Julia dejó la taza en la mesa y abrió el cuaderno por donde lo había dejado. «¿Te acuerdas del camino que baja hasta el río?», preguntó. Martín asintió despacio. Había vuelto a recorrerlo aquella mañana; sin embargo, el puente parecía distinto.",
 "En el documento de práctica, la presión arterial quedó registrada como ciento veinte sobre ochenta. El informe decía: «No se confirmó la hipótesis». La cifra de 0,5 mL aparecía debajo de un recuadro con la hora, 08:30. El ejercicio consistía en comprobar los decimales, las unidades y las negaciones. Se trataba de un caso ficticio.",
 "El viento movió las hojas del patio; en el silencio posterior se oyó cómo alguien cerraba una puerta. «¡Espera!», exclamó Martín. Julia no se volvió. En el margen del cuaderno había encontrado tres palabras escritas con tinta azul: vuelve por aquí. Nadie explicó de dónde habían salido… solo se sabía que la letra no era de ninguno de ellos.",
 "En clase, la profesora explicó que una medida aislada no responde todas las preguntas. Pidió al grupo comparar dos resultados, conservar los valores originales y describir las diferencias con sus propias palabras. ¿Qué datos se repiten? ¿Cuáles cambiaron? Al terminar, cada persona leyó su resumen en voz alta y dejó una copia junto al registro."
)

internal fun buildEnduranceText(minutes:Int):String {
 require(minutes in EnduranceCase.entries.map(EnduranceCase::minutes))
 val target=minutes*180
 return buildString {
  var words=0
  var index=0
  while(words<target) {
   val paragraph=enduranceParagraphs[index++%enduranceParagraphs.size]
   if(isNotEmpty()) append("\n\n")
   append(paragraph)
   words+=paragraph.count { it==' ' }+1
  }
 }.trimEnd()
}

internal class EnduranceRun(private val context:Context,case:EnduranceCase) {
 private val started=SystemClock.elapsedRealtime()
 private val power=context.getSystemService(PowerManager::class.java)
 private val battery=context.getSystemService(BatteryManager::class.java)
 private val folder=case.folder(context)
 private val file=AtomicFile(File(folder,"report-${System.currentTimeMillis()}.json"))
 private val values=JSONObject().put("schema",1).put("nominal_minutes",case.minutes)
  .put("started_utc_ms",System.currentTimeMillis()).put("voice","Piper DaveFX")
  .put("android_sdk",Build.VERSION.SDK_INT).put("device_model",Build.MODEL)
  .put("hardware",Build.HARDWARE).put("abi",Build.SUPPORTED_ABIS.firstOrNull())
  .put("battery_start_pct",batteryPercent())
 private var lastWrite=-5000L
 private var lastStage:ConversionStage?=null
 private var peakPss=0
 private var peakThermal=0
 private var firstAudio:Long?=null
 private var verifiedAudioMs=0L
 private val milestones=JSONArray()
 private var finishedAt:Long?=null
 private var result:JSONObject?=null

 fun verifyFragment(file:File) {
  val duration=checkNotNull(neuralWavDuration(file)) { "Fragmento WAV de diagnóstico incompleto" }
  val previous=verifiedAudioMs
  verifiedAudioMs+=duration
  for(case in EnduranceCase.entries) {
   val threshold=case.minutes*60_000L
   if(previous<threshold && verifiedAudioMs>=threshold) milestones.put(JSONObject()
    .put("audio_ms",verifiedAudioMs).put("elapsed_ms",SystemClock.elapsedRealtime()-started)
    .put("threshold_minutes",case.minutes))
  }
 }

 fun captureOutputs() {
  finishedAt=SystemClock.elapsedRealtime()
  val wave=File(folder,"audio-$ENDURANCE_VOICE.wav")
  val mp3=File(folder,"audio-$ENDURANCE_VOICE.mp3")
  val signal=neuralSignal(wave)
  val outputs=JSONObject().put("wav_valid",signal!=null).put("wav_bytes",wave.length()).put("mp3_bytes",mp3.length())
  if(signal!=null) outputs.put("audio_ms",signal.durationMs).put("longest_quiet_ms",signal.longestQuietMs)
   .put("wav_sha256",fragmentDigest(wave))
  if(mp3.isFile) outputs.put("mp3_sha256",fragmentDigest(mp3))
  result=outputs
 }

 private fun batteryPercent()=battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 }

 fun record(job:BookConversion,generated:Int,synthesisMs:Long,loadMs:Long) {
  val elapsed=(finishedAt ?: SystemClock.elapsedRealtime())-started
  if(firstAudio==null && generated>0) firstAudio=elapsed
  if(job.stage==lastStage && elapsed-lastWrite<5_000 && job.completed<job.total) return
  lastStage=job.stage
  lastWrite=elapsed
  peakPss=maxOf(peakPss,Debug.getPss().toInt())
  if(Build.VERSION.SDK_INT>=29) peakThermal=maxOf(peakThermal,power.currentThermalStatus)
  values.put("state",job.stage.name).put("elapsed_ms",elapsed).put("load_ms",loadMs)
   .put("synthesis_ms",synthesisMs).put("first_new_audio_ms",firstAudio ?: JSONObject.NULL)
   .put("fragments_total",job.total).put("fragments_completed",job.completed)
   .put("fragments_generated_this_run",generated).put("fragments_reused_this_run",(job.completed-generated).coerceAtLeast(0))
   .put("peak_sampled_pss_kib",peakPss).put("peak_android_thermal_status",peakThermal)
   .put("battery_end_pct",batteryPercent())
   .put("verified_audio_ms_excluding_joins",verifiedAudioMs).put("milestones",milestones)
   .put("failed_fragments",if(job.stage==ConversionStage.ERROR && job.total>job.completed) 1 else 0)
   .put("automatic_retries",0).put("detail",job.detail ?: JSONObject.NULL)
  if(job.stage==ConversionStage.DONE) {
   result?.let { outputs ->
    for(key in outputs.keys()) values.put(key,outputs.get(key))
    val duration=outputs.optLong("audio_ms")
    if(job.completed==generated && duration>0) values.put("total_rtf",elapsed.toDouble()/duration)
   }
  }
  val output=file.startWrite()
  try {
   output.write(values.toString().toByteArray())
   file.finishWrite(output)
  } catch(error:Exception) {
   file.failWrite(output)
   throw error
  }
 }
}

internal fun exportEndurance(context:Context):JSONObject {
 val reports=JSONArray()
 for(case in EnduranceCase.entries) {
  val files=case.folder(context).listFiles().orEmpty()
   .filter { it.isFile && it.name.startsWith("report-") && it.extension=="json" }.sortedBy(File::getName)
  for(file in files) {
   try {
    val record=JSONObject(AtomicFile(file).openRead().bufferedReader().use { it.readText() })
    val stage=ConversionStage.valueOf(record.getString("state"))
    if(stage.active && ConversionJobs.activeBook!=case.id) record.put("state",ConversionStage.INTERRUPTED.name)
    reports.put(record)
   } catch(error:Exception) {
    Log.w("VoxEndurance","No se pudo leer un informe",error)
   }
  }
 }
 return JSONObject().put("schema",1).put("runs",reports)
}

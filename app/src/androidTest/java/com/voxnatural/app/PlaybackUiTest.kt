package com.voxnatural.app

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class PlaybackUiTest {
 private val instrumentation=InstrumentationRegistry.getInstrumentation()
 private val context=instrumentation.targetContext

 @Test fun openingAndMinimizingKeepsTheSamePlaybackRunning() {
  assumeTrue(InstrumentationRegistry.getArguments().getString("isolatedPlayback")=="true")
  val prefs=context.getSharedPreferences(PLAYBACK_PREFS,Context.MODE_PRIVATE)
  val folder=File(context.filesDir,"library/${UUID.randomUUID()}").apply { mkdirs() }
  val audio=File(folder,"audio-300.wav")
  val position=PlaybackService.positionKey(audio)
  val oldPath=prefs.getString("lastAudioPath",null)
  val oldPrompt=prefs.getBoolean("notificationPrompted",false)
  val oldGrid=prefs.all["grid"] as? Boolean
  prefs.edit().putBoolean("notificationPrompted",true).putBoolean("grid",false).commit()
  File(folder,"name").writeText("Audiolibro de prueba.txt")
  File(folder,"text").writeText("Prueba de reproducción.")
  writeWave(audio)
  var opened:MainActivity?=null
  try {
   val activity=instrumentation.startActivitySync(Intent(context,MainActivity::class.java)
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)) as MainActivity
   opened=activity
   eventually(activity) { root -> click(root,"Escuchar Audiolibro de prueba") }
   eventually(activity) { root ->
    texts(root).any { "00:22 total" in it } && allViews(root).any { it.contentDescription=="Pausar" && it.isShown }
   }
   eventually(activity) { root -> click(root,"Minimizar reproductor") }
   eventually(activity) { root ->
    texts(root).contains("Mi biblioteca") && allViews(root).any { it.contentDescription=="Pausar audiolibro" && it.isShown }
   }
   val before=prefs.getInt(position,0)
   instrumentation.runOnMainSync { activity.moveTaskToBack(true) }
   val deadline=SystemClock.elapsedRealtime()+9000
   while(prefs.getInt(position,0)<=before && SystemClock.elapsedRealtime()<deadline) SystemClock.sleep(150)
   assertTrue("Playback position should advance with the activity in the background",prefs.getInt(position,0)>before)
  } finally {
   opened?.let { activity -> instrumentation.runOnMainSync { activity.finish() } }
   context.stopService(Intent(context,PlaybackService::class.java))
   instrumentation.waitForIdleSync()
   prefs.edit().putString("lastAudioPath",oldPath).putBoolean("notificationPrompted",oldPrompt).remove(position).apply()
   prefs.edit().apply { if(oldGrid==null) remove("grid") else putBoolean("grid",oldGrid) }.apply()
   folder.deleteRecursively()
  }
 }

 @Test fun startsAProgressiveStreamOnlyAfterBufferAndAdvancesToNextFragment() {
  assumeTrue(InstrumentationRegistry.getArguments().getString("isolatedPlayback")=="true")
  val prefs=context.getSharedPreferences(PLAYBACK_PREFS,Context.MODE_PRIVATE)
  val folder=File(context.filesDir,"library/${UUID.randomUUID()}").apply { mkdirs() }
  val parts=neuralParts(folder,300).apply { mkdirs() }
  val oldPrompt=prefs.getBoolean("notificationPrompted",false)
  val oldGrid=prefs.all["grid"] as? Boolean
  val oldPath=prefs.getString("lastAudioPath",null)
  val oldVoice=prefs.getInt("lastStreamVoice",-1)
  val oldCheckpoint=prefs.getString("lastStreamCheckpoint",null)
  val position="progressive:${folder.name}:${parts.name}"
  prefs.edit().putBoolean("notificationPrompted",true).putBoolean("grid",false).commit()
  File(folder,"name").writeText("Beta 4 progresiva.txt")
  File(folder,"text").writeText("Primera página. Segunda página.")
  File(parts,"progressive-count").writeText("3")
  writeWave(File(parts,"0.wav"),2)
  File(parts,"0.done").writeText("ok")
  ConversionJobs.activeBook=folder.name
  ConversionJobs(context).write(folder.name,BookConversion(300,ConversionStage.GENERATING,1,3,
   System.currentTimeMillis(),null,null))
  var opened:MainActivity?=null
  try {
   val activity=instrumentation.startActivitySync(Intent(context,MainActivity::class.java)
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)) as MainActivity
   opened=activity
   eventually(activity) { root -> click(root,"Escuchar durante la conversión") }
   eventually(activity) { root -> texts(root).contains("Preparando el búfer de inicio") }
   assertTrue(prefs.getInt(position,0)==0)
   writeWave(File(parts,"1.wav"),2)
   File(parts,"1.done").writeText("ok")
   eventually(activity) { root -> texts(root).any { it=="Búfer agotado · esperando el siguiente fragmento" } }
   assertTrue("Both available fragments should have played",prefs.getInt(position,0)==4000)
   writeWave(File(parts,"2.wav"),2)
   File(parts,"2.done").writeText("ok")
   eventually(activity) { prefs.getInt(position,0)==6000 }
  } finally {
   opened?.let { activity -> instrumentation.runOnMainSync { activity.finish() } }
   context.stopService(Intent(context,PlaybackService::class.java))
   instrumentation.waitForIdleSync()
   prefs.edit().putString("lastAudioPath",oldPath).putBoolean("notificationPrompted",oldPrompt)
    .putInt("lastStreamVoice",oldVoice).putString("lastStreamCheckpoint",oldCheckpoint)
    .remove(position).remove("$position:merged").apply()
   context.getSharedPreferences("jobs",Context.MODE_PRIVATE).edit().remove("book:${folder.name}").apply()
   ConversionJobs.activeBook=null
   prefs.edit().apply { if(oldGrid==null) remove("grid") else putBoolean("grid",oldGrid) }.apply()
   folder.deleteRecursively()
  }
 }

 private fun eventually(activity:MainActivity, condition:(View)->Boolean) {
  val deadline=SystemClock.elapsedRealtime()+7000
  var satisfied=false
  while(!satisfied && SystemClock.elapsedRealtime()<deadline) {
   instrumentation.runOnMainSync { satisfied=condition(activity.findViewById(android.R.id.content)) }
   if(!satisfied) SystemClock.sleep(100)
  }
  assertTrue("Expected control or state was not found",satisfied)
 }

 private fun click(root:View,text:String):Boolean =
  allViews(root).firstOrNull { it.isShown && it.isClickable &&
   (it.contentDescription==text || it is Button && it.text.toString()==text) }?.performClick()==true

 private fun texts(root:View)=allViews(root).filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }
 private fun allViews(view:View):List<View> =
  listOf(view)+if(view is ViewGroup) (0 until view.childCount).flatMap { allViews(view.getChildAt(it)) } else emptyList()

 private fun writeWave(file:File, seconds:Int=22) {
  val rate=16000
  val frames=rate*seconds
  val header=ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
  header.put("RIFF".toByteArray()).putInt(36+frames*2).put("WAVEfmt ".toByteArray())
  header.putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate*2).putShort(2).putShort(16)
  header.put("data".toByteArray()).putInt(frames*2)
  file.outputStream().use {
   it.write(header.array())
   it.write(ByteArray(frames*2))
  }
 }
}

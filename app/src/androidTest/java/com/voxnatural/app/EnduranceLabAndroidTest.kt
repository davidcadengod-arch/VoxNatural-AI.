package com.voxnatural.app

import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class EnduranceLabAndroidTest {
 @Test fun producesThirtyMinutesOfUninterruptedOfflineAudio() {
  val instrumentation=InstrumentationRegistry.getInstrumentation()
  val app=instrumentation.targetContext
  val test=EnduranceCase.THIRTY
  val folder=test.folder(app)
  assertEquals(1,Settings.Global.getInt(app.contentResolver,Settings.Global.AIRPLANE_MODE_ON))
  test.prepare(app)
  val jobs=ConversionJobs(app)
  val activity=instrumentation.startActivitySync(Intent(app,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
  try {
   instrumentation.runOnMainSync {
    activity.startForegroundService(Intent(app,ConvertService::class.java).setAction(ConvertService.RUN_ENDURANCE)
     .putExtra("id",test.id))
   }
   val deadline=SystemClock.elapsedRealtime()+720_000
   while(SystemClock.elapsedRealtime()<deadline) {
    val job=jobs.read(test.id)
    assertNotEquals(job?.detail,ConversionStage.ERROR,job?.stage)
    if(job?.stage==ConversionStage.DONE && ConversionJobs.activeBook!=test.id) break
    SystemClock.sleep(500)
   }
   val report=exportEndurance(app)
   File(app.filesDir,"qa-endurance-30-report.json").writeText(report.toString(2))
   assertEquals("30-minute diagnostic reached its time limit",ConversionStage.DONE,jobs.read(test.id)?.stage)
   val runs=report.getJSONArray("runs")
   val final=runs.getJSONObject(runs.length()-1)
   assertTrue(final.toString(),final.getLong("audio_ms")>=1_800_000)
   assertTrue(final.getLong("verified_audio_ms_excluding_joins")>=1_800_000)
   assertTrue(final.getLong("longest_quiet_ms")<5000)
   assertEquals(final.getInt("fragments_total"),final.getInt("fragments_generated_this_run"))
   assertTrue(final.getBoolean("wav_valid"))
   assertTrue(final.getLong("mp3_bytes")>0)
   assertEquals(0,final.getInt("failed_fragments"))
   assertTrue(final.getDouble("total_rtf")>0)
  } finally {
   instrumentation.runOnMainSync(activity::finish)
   if(ConversionJobs.activeBook!=test.id) folder.deleteRecursively()
  }
 }

 @Test fun resumesAnOfflineDiagnosticAndExportsVerifiedMetrics() {
  val instrumentation=InstrumentationRegistry.getInstrumentation()
  val app=instrumentation.targetContext
  val test=EnduranceCase.ONE
  val folder=test.folder(app)
  assertEquals(1,Settings.Global.getInt(app.contentResolver,Settings.Global.AIRPLANE_MODE_ON))
  assertFalse(File(app.filesDir,"library/${test.id}").exists())
  test.prepare(app)
  val jobs=ConversionJobs(app)
  val activity=instrumentation.startActivitySync(Intent(app,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
  fun command(action:String) {
   instrumentation.runOnMainSync {
    val request=Intent(app,ConvertService::class.java).setAction(action).putExtra("id",test.id)
    if(action==ConvertService.RUN_ENDURANCE) activity.startForegroundService(request) else activity.startService(request)
   }
  }
  fun waitFor(condition:(BookConversion)->Boolean):BookConversion {
   val deadline=SystemClock.elapsedRealtime()+180_000L
   while(SystemClock.elapsedRealtime()<deadline) {
    val job=jobs.read(test.id)
    if(job!=null) {
     assertNotEquals(job.detail,ConversionStage.ERROR,job.stage)
     if(condition(job)) return job
    }
    SystemClock.sleep(25)
   }
   throw AssertionError("Diagnostic timed out: ${jobs.read(test.id)}")
  }
  try {
   command(ConvertService.RUN_ENDURANCE)
   waitFor { it.stage==ConversionStage.GENERATING && it.completed>0 && it.completed<it.total }
   command(ConvertService.PAUSE)
   val paused=waitFor { it.stage==ConversionStage.PAUSED && ConversionJobs.activeBook!=test.id }
   assertTrue(paused.completed in 1 until paused.total)
   val parts=latestNeuralParts(folder,ENDURANCE_VOICE)
   val first=File(parts,"0.wav")
   assertTrue(reusableFragment(first,File(parts,"0.done")))
   val digest=fragmentDigest(first)
   val modified=first.lastModified()
   command(ConvertService.RUN_ENDURANCE)
   val done=waitFor { it.stage==ConversionStage.DONE && ConversionJobs.activeBook!=test.id }
   assertEquals(done.total,done.completed)
   assertEquals(digest,fragmentDigest(first))
   assertEquals(modified,first.lastModified())
   assertFalse(File(app.filesDir,"library/${test.id}").exists())
   val report=exportEndurance(app)
   val runs=report.getJSONArray("runs")
   assertEquals("PAUSED",runs.getJSONObject(0).getString("state"))
   val final=runs.getJSONObject(1)
   assertTrue(final.getBoolean("wav_valid"))
   assertEquals("DONE",final.getString("state"))
   assertEquals(paused.completed,final.getInt("fragments_reused_this_run"))
   val wave=File(folder,"audio-$ENDURANCE_VOICE.wav")
   assertEquals(fragmentDigest(wave),final.getString("wav_sha256"))
   assertTrue(final.getLong("mp3_bytes")>0)
   assertTrue(final.getLong("audio_ms")>0)
   assertFalse(final.has("total_rtf"))
   File(app.filesDir,"qa-endurance-report.json").writeText(report.toString(2))
  } finally {
   instrumentation.runOnMainSync(activity::finish)
   if(ConversionJobs.activeBook!=test.id) folder.deleteRecursively()
  }
 }
}

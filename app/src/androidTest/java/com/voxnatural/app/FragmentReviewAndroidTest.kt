package com.voxnatural.app

import android.content.Intent
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class FragmentReviewAndroidTest {
 @Test fun regeneratesBeforeReplacingAndKeepsBothFormatsPlayable() {
  val instrumentation=InstrumentationRegistry.getInstrumentation()
  val context=instrumentation.targetContext
  val book=File(context.filesDir,"library/${UUID.randomUUID()}").apply { mkdirs() }
  File(book,"name").writeText("Prueba de reemplazo.txt")
  File(book,"text").writeText("La tarde se apagó lentamente.\n\nAna cerró el cuaderno.")
  val jobs=ConversionJobs(context)
  val activity=instrumentation.startActivitySync(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

  fun convert(fragment:Int,approve:Boolean,stage:ConversionStage) {
   instrumentation.runOnMainSync {
    activity.startForegroundService(Intent(context,ConvertService::class.java).putExtra("id",book.name)
     .putExtra("sid",100).putExtra("fragment",fragment).putExtra("acceptFragment",approve)
     .putExtra("conversionMode",ConversionMode.CONTINUOUS.name)
     .putExtra("retakeCadence",RetakeCadence.GENTLE.name))
   }
   val deadline=SystemClock.elapsedRealtime()+120_000
   while(SystemClock.elapsedRealtime()<deadline) {
    val state=jobs.read(book.name)
    assertNotEquals(state?.detail,ConversionStage.ERROR,state?.stage)
    if(state?.stage==stage && ConversionJobs.activeBook==null) return
    SystemClock.sleep(150)
   }
   fail("Stage $stage not reached. Last state ${jobs.read(book.name)}")
  }

  try {
   convert(-1,false,ConversionStage.DONE)
   val wav=File(book,"audio-100.wav")
   val mp3=File(book,"audio-100.mp3")
   val oldWav=fragmentDigest(wav)
   val oldMp3=fragmentDigest(mp3)
   val directory=completedNeuralParts(book,100)
   assertTrue(File(directory,ADAPTIVE_PAUSE_MARKER).isFile)
   fun assertTimelineMatchesExport() {
    val stream=requireNotNull(ProgressiveAudio.open(book,100))
    stream.refresh()
    assertEquals(2,stream.available)
    val duration=requireNotNull(neuralWavDuration(wav))
    assertEquals(duration.toDouble(),stream.positionInMergedAudio(stream.duration).toDouble(),2.0)
   }
   assertTimelineMatchesExport()
   convert(0,false,ConversionStage.REVIEW)
   val review=FragmentReview.at(directory,0)
   assertTrue(review.verify())
   assertEquals(oldWav,fragmentDigest(wav))
   assertEquals(oldMp3,fragmentDigest(mp3))
   val replacement=fragmentDigest(review.candidate)
   assertNotEquals(fragmentDigest(review.original),replacement)
   val evidence=File(context.filesDir,"qa-fragment-review").apply { mkdirs() }
   review.original.copyTo(File(evidence,"original.wav"),overwrite=true)
   review.candidate.copyTo(File(evidence,"proposal.wav"),overwrite=true)
   File(evidence,"SHA256SUMS").writeText("${fragmentDigest(review.original)}  original.wav\n$replacement  proposal.wav\n")
   convert(0,true,ConversionStage.DONE)
   assertEquals(replacement,fragmentDigest(review.original))
   assertTrue(reusableFragment(review.original,File(directory,"0.done")))
   assertFalse(review.candidate.exists())
   assertTrue(validNeuralWav(wav))
   assertTrue(mp3.length()>1024)
   assertTimelineMatchesExport()
  } finally {
   instrumentation.runOnMainSync(activity::finish)
   if(ConversionJobs.activeBook!=book.name) book.deleteRecursively()
  }
 }

 @Test fun rollsBackInterruptedPublication() {
  val context=InstrumentationRegistry.getInstrumentation().targetContext
  val book=File(context.cacheDir,UUID.randomUUID().toString()).apply { mkdirs() }
  try {
   val stage=RecordingReplacement.stage(book)
   val path=neuralParts(book,100).apply { mkdirs() }.name
   val names=listOf("audio-100.wav","audio-100.mp3","$path/0.wav","$path/0.done")
   names.forEachIndexed { i,name ->
    File(stage,"backup-$i").writeText("original $i")
    if(i<2) File(book,name).writeText("published $i")
   }
   atomicText(File(stage,"targets.json"),JSONArray(names).toString())
   assertTrue(RecordingReplacement.recoverIfNeeded(book))
   names.forEachIndexed { i,name -> assertEquals("original $i",File(book,name).readText()) }
   assertFalse(stage.exists())
  } finally { book.deleteRecursively() }
 }
}

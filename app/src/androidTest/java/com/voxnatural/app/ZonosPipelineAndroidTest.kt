package com.voxnatural.app

import android.content.Intent
import android.media.MediaPlayer
import android.os.SystemClock
import android.provider.Settings
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class ZonosPipelineAndroidTest {
 @Test fun convertsAnOfflineBookWithTheInstalledCandidateAndPublishesBothFormats() {
  val instrumentation=InstrumentationRegistry.getInstrumentation()
  val app=instrumentation.targetContext
  val available=ZonosExperiment.available(app)
  assertEquals(available,availableNarrators(app).any { it.id==ZONOS_LAB_ID })
  assumeTrue(app.packageName=="com.voxnatural.app.zonoslab")
  assertTrue("The pinned candidate must be provisioned in the laboratory",available)
  assertEquals(1,Settings.Global.getInt(app.contentResolver,Settings.Global.AIRPLANE_MODE_ON))
  val book=File(app.filesDir,"library/${UUID.randomUUID()}").apply { mkdirs() }
  File(book,"name").writeText("Validación de narración.txt")
  File(book,"text").writeText("«Te veré mañana», dijo Ana entre lágrimas.\n\n«Te veré mañana», dijo Ana con alegría.")
  val jobs=ConversionJobs(app)
  val activity=instrumentation.startActivitySync(Intent(app,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
  try {
   instrumentation.runOnMainSync {
    activity.startForegroundService(Intent(app,ConvertService::class.java).putExtra("id",book.name)
     .putExtra("sid",ZONOS_LAB_ID).putExtra("conversionMode",ConversionMode.CONTINUOUS.name))
   }
   val until=SystemClock.elapsedRealtime()+420_000
   while(SystemClock.elapsedRealtime()<until &&
     (jobs.read(book.name)?.stage!=ConversionStage.DONE || ConversionJobs.activeBook==book.name)) {
    val job=jobs.read(book.name)
    assertNotEquals(job?.detail,ConversionStage.ERROR,job?.stage)
    SystemClock.sleep(200)
   }
   val job=jobs.read(book.name)
   assertEquals(job?.detail,ConversionStage.DONE,job?.stage)
   val wav=File(book,"audio-$ZONOS_LAB_ID.wav")
   val mp3=File(book,"audio-$ZONOS_LAB_ID.mp3")
   assertTrue(validNeuralWav(wav))
   for(file in listOf(wav,mp3)) {
    val player=MediaPlayer()
    try {
     player.setDataSource(file.absolutePath)
     player.prepare()
     assertTrue("Unplayable ${file.extension}",player.duration>=1000)
    } finally { player.release() }
   }
   val parts=completedNeuralParts(book,ZONOS_LAB_ID)
   val fragments=requireNotNull(readPlan(parts,ZONOS_LAB_ID)).fragments
   val grief=fragments.indexOfFirst { it.cue==DeliveryCue.GRIEF }
   val joy=fragments.indexOfFirst { it.cue==DeliveryCue.JOY }
   assertTrue(grief>=0 && joy>=0)
   assertEquals(fragments[grief].text,fragments[joy].text)
   val griefWav=File(parts,"$grief.wav")
   val joyWav=File(parts,"$joy.wav")
   assertTrue(reusableFragment(griefWav,File(parts,"$grief.done")))
   assertTrue(reusableFragment(joyWav,File(parts,"$joy.done")))
   assertNotEquals(fragmentDigest(griefWav),fragmentDigest(joyWav))
   val output=File(app.filesDir,"qa-zonos-pipeline").apply { mkdirs() }
   val evidence=listOf(wav,mp3).map { it.copyTo(File(output,it.name),overwrite=true) } +
    listOf(griefWav.copyTo(File(output,"grief.wav"),overwrite=true),joyWav.copyTo(File(output,"joy.wav"),overwrite=true))
   File(output,"SHA256SUMS").writeText(evidence.joinToString("\n",postfix="\n") { "${fragmentDigest(it)}  ${it.name}" })
   File(output,"installed.txt").writeText(StorageInventory.read(app).evidence())
  } finally {
   instrumentation.runOnMainSync(activity::finish)
   if(ConversionJobs.activeBook!=book.name) book.deleteRecursively()
  }
 }
}

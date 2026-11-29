package com.voxnatural.app

import android.content.Intent
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class ConversionQueueAndroidTest {
 @Test fun processesTwoBooksConsecutivelyAndClearsCompletedRequests() {
  val instrumentation=InstrumentationRegistry.getInstrumentation()
  val context=instrumentation.targetContext
  val queue=ConversionQueue(context)
  val jobs=ConversionJobs(context)
  val folders=listOf("La campana sonó al amanecer.", "El agua bajaba tranquila por el valle.").map { text ->
   File(context.filesDir,"library/${UUID.randomUUID()}").apply {
    mkdirs()
    File(this,"name").writeText("Prueba de cola.txt")
    File(this,"text").writeText(text)
   }
  }
  val ids=folders.map(File::getName)
  val foreground=instrumentation.startActivitySync(Intent(context,MainActivity::class.java)
   .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
  try {
   assertNull(ConversionJobs.activeBook)
   assertTrue(queue.entries().isEmpty())
   ids.forEach { id -> assertTrue(queue.enqueue(QueuedConversion(id,100,PocketMode.ORIGINAL,NarrationProfile.NEUTRAL))) }
   instrumentation.runOnMainSync {
    foreground.startForegroundService(Intent(context,ConvertService::class.java).setAction(ConvertService.RUN_QUEUE))
   }
   val deadline=SystemClock.elapsedRealtime()+120_000
   while(SystemClock.elapsedRealtime()<deadline) {
    val first=jobs.read(ids[0])
    val second=jobs.read(ids[1])
    assertNotEquals(first?.detail,ConversionStage.ERROR,first?.stage)
    assertNotEquals(second?.detail,ConversionStage.ERROR,second?.stage)
    if(second!=null) assertEquals(ConversionStage.DONE,first?.stage)
    if(second?.stage==ConversionStage.DONE && ConversionJobs.activeBook==null && queue.entries().isEmpty()) break
    SystemClock.sleep(150)
   }
   assertTrue(queue.entries().isEmpty())
   folders.forEach { folder ->
    assertEquals(ConversionStage.DONE,jobs.read(folder.name)?.stage)
    assertTrue(validNeuralWav(File(folder,"audio-100.wav")))
    assertTrue(File(folder,"audio-100.mp3").length()>1024)
   }
  } finally {
   val active=ConversionJobs.activeBook?.takeIf { it in ids }
   if(active!=null) context.startService(Intent(context,ConvertService::class.java)
    .setAction(ConvertService.PAUSE).putExtra("id",active))
   instrumentation.runOnMainSync(foreground::finish)
   ids.filter { it!=active }.forEach(queue::remove)
   folders.filter { it.name!=active }.forEach(File::deleteRecursively)
  }
 }
}

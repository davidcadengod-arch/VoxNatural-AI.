package com.voxnatural.app

import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Test

class PocketPerformanceTest {
 @Test fun measurePocketProfilesOnDevice() {
  val instrumentation=InstrumentationRegistry.getInstrumentation()
  assumeTrue(InstrumentationRegistry.getArguments().getString("pocketPerf")=="true")
  val context=instrumentation.targetContext
  val reference=NeuralVoice.loadReference(context)
  val power=context.getSystemService(PowerManager::class.java)
  val output=File.createTempFile("pocket-b4-", ".wav",context.cacheDir)
  val corpus=listOf(
   "La mañana llegó lentamente. —¿Qué encontraremos al otro lado? —preguntó Ana. Nadie contestó.",
   "El informe describe una dosis de dos coma cinco miligramos. ¿Cuándo será la próxima consulta?"
  )
  try {
   for(profile in PocketMode.entries) {
    val start=SystemClock.elapsedRealtime()
    NeuralVoice(context,300,profile).use { voice ->
     Log.i("VoxPocketPerf","threads=${profile.threads} init_ms=${SystemClock.elapsedRealtime()-start}")
     repeat(3) {
      for(text in corpus) {
       val before=SystemClock.elapsedRealtime()
       voice.generate(text,output,reference.first,reference.second)
       val elapsed=SystemClock.elapsedRealtime()-before
       val length=neuralWavDuration(output)
       assertNotNull(length)
       val thermal=if(Build.VERSION.SDK_INT>=29) power.currentThermalStatus else -1
       Log.i("VoxPocketPerf","threads=${profile.threads} synthesis_ms=$elapsed audio_ms=$length " +
        "rtf=${elapsed/requireNotNull(length).toDouble()} pss_kib=${Debug.getPss()} thermal=$thermal")
       output.delete()
      }
     }
    }
   }
  } finally { output.delete() }
 }
}

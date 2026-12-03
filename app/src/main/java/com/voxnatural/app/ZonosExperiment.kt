package com.voxnatural.app

import android.content.Context
import android.os.Build
import java.io.File

internal const val ZONOS_LAB_ID = 400
internal const val ZONOS_LAB_DIRECTORY = "zonos-lab-v2"

internal interface NeuralSynthesis : AutoCloseable {
 fun generateSegment(text:String,out:File,referenceAudio:FloatArray?,referenceSampleRate:Int,
  speaker:Int,cue:DeliveryCue,retake:RetakeCadence=RetakeCadence.ORIGINAL,checkActive:()->Unit={})
}

internal fun openNeuralVoice(context:Context,voice:Int,mode:PocketMode=PocketMode.ORIGINAL,
 profile:NarrationProfile=NarrationProfile.NEUTRAL):NeuralSynthesis =
 if(voice==ZONOS_LAB_ID) ZonosExperiment.open(context) else NeuralVoice(context,voice,mode,profile)

internal object ZonosExperiment {
 private data class Asset(val name:String,val bytes:Long,val sha256:String)
 private val backbone=Asset("backbone-ptq.gguf",663_150_624,"66fceb6d73a8c30bde80249e4112bb308380ab7f3384fa11c8e4048115e4ceec")
 private val decoder=Asset("zac-keep2.gguf",452_325_440,"834e5b70b88294afc3c702a478487e0664dcc6b574c16fc6167d72444aabeafd")
 private val steering=Asset("steer.gguf",204_960,"6e8e3f86e89a09801ce083b9286f43263ec696acfaff72e25aca537aa9efa90c")
 private val assets=listOf(backbone,decoder,steering)
 private var verified:List<Pair<String,Long>>?=null

 private fun folder(context:Context)=File(context.filesDir.canonicalFile,ZONOS_LAB_DIRECTORY)

 fun available(context:Context):Boolean=Build.VERSION.SDK_INT>=35 && runCatching {
  context.assets.open("neural-lab/zonos.txt").use { it.read() }!=-1 && assets.all { asset ->
   val file=File(folder(context),asset.name)
   file.isFile && file.length()==asset.bytes && file.absoluteFile==file.canonicalFile
  }
 }.getOrDefault(false)

 @Synchronized fun open(context:Context):NeuralSynthesis {
  require(available(context)) { "El piloto ZONOS requiere una instalación de laboratorio verificada" }
  require(StorageInventory.read(context).required<=MAX_INSTALLED_BYTES) { "El motor excedería el límite de almacenamiento" }
  val files=assets.map { File(folder(context),it.name) }
  val revision=files.map { it.path to it.lastModified() }
  if(revision!=verified) {
   files.zip(assets).forEach { (file,asset) ->
    require(fragmentDigest(file)==asset.sha256) { "El archivo ${asset.name} no coincide con la revisión del piloto" }
   }
   verified=revision
  }
  return ZonosVoice(ZonosJni.load(files[0].path.toByteArray(),files[1].path.toByteArray(),files[2].path.toByteArray(),2))
 }

 private class ZonosVoice(private val session:Long):NeuralSynthesis {
  override fun generateSegment(text:String,out:File,referenceAudio:FloatArray?,referenceSampleRate:Int,
   speaker:Int,cue:DeliveryCue,retake:RetakeCadence,checkActive:()->Unit) {
   require(speaker==ZONOS_LAB_ID && retake==RetakeCadence.ORIGINAL) { "ZONOS piloto usa una sola voz y su ritmo nativo" }
   val direction=when(cue) {
    DeliveryCue.GRIEF -> "emotions.sad"
    DeliveryCue.JOY -> "emotions.happy"
    else -> null
   }
   val steering=direction?.toByteArray()
   recoverZonosSegment(text,out,checkActive) { passage,candidate,seed ->
    ZonosJni.synthesize(session,passage.toByteArray(),candidate.absolutePath.toByteArray(),steering,seed)
   }
  }

  override fun close()=ZonosJni.close(session)
 }
}

internal object ZonosJni {
 init { System.loadLibrary("zonos_pilot") }
 external fun load(backbone:ByteArray,decoder:ByteArray,steering:ByteArray,threads:Int):Long
 external fun synthesize(session:Long,text:ByteArray,out:ByteArray,direction:ByteArray?,seed:Int):LongArray
 external fun close(session:Long)
}

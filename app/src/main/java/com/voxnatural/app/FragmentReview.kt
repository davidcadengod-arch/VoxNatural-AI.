package com.voxnatural.app

import java.io.File
import org.json.JSONObject

internal enum class RetakeCadence(val label:String,val rate:Float) {
 ORIGINAL("Mantener el ritmo",1f), GENTLE("Ritmo más pausado",.94f), LIVELY("Ritmo más ágil",1.06f);

 companion object {
  fun read(value:String?)=entries.find { it.name==value } ?: ORIGINAL
 }
}

internal data class FragmentReview(val index:Int,val original:File,val candidate:File) {
 fun verify():Boolean = runCatching {
  val info=File(candidate.parentFile,"review-$index.json")
  require(info.length() in 2L..4096L)
  val record=JSONObject(info.readText())
  validNeuralWav(original) && validNeuralWav(candidate) &&
   fragmentDigest(original)==record.getString("original") && fragmentDigest(candidate)==record.getString("candidate")
 }.getOrDefault(false)

 fun publish(candidateFile:File) {
  check(validNeuralWav(candidateFile) && validNeuralWav(original)) { "La muestra o el audio original no son válidos" }
  val record=JSONObject().put("original",fragmentDigest(original)).put("candidate",fragmentDigest(candidateFile))
  check(candidateFile.renameTo(candidate)) { "No se pudo guardar la muestra" }
  atomicText(File(candidate.parentFile,"review-$index.json"),record.toString())
 }

 fun discard() {
  File(candidate.parentFile,"review-$index.json").delete()
  candidate.delete()
 }

 companion object {
  fun at(parts:File,index:Int):FragmentReview {
   require(index>=0)
   return FragmentReview(index,File(parts,"$index.wav"),File(parts,"review-$index.wav"))
  }
 }
}

internal fun generationFingerprint(sid:Int,profile:NarrationProfile,mode:PocketMode,reference:Pair<FloatArray,Int>?):String {
 val runtime=when {
  sid==ZONOS_LAB_ID -> ZONOS_LAB_DIRECTORY
  USES_ESPEAK_DATA -> "1"
  else -> "2"
 }
 return ConversionIdentity.key("voice=$sid:profile=${profile.name}:mode=${mode.name}:runtime=$runtime",reference)
}

internal fun remapFragmentPosition(position:Int,start:Int,oldLength:Int,newLength:Int):Int = when {
 position<=start -> position
 position.toLong()>=start.toLong()+oldLength ->
  (position.toLong()-oldLength+newLength).coerceIn(0L,Int.MAX_VALUE.toLong()).toInt()
 else -> (start.toLong()+(position-start).toLong()*newLength/oldLength).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
}

internal fun remapRetakePosition(position:Int,start:Int,oldLength:Int,newLength:Int,
 oldBefore:Int,newBefore:Int,oldAfter:Int,newAfter:Int):Int {
 val beforeStart=start-oldBefore
 val afterLeadingPause=remapFragmentPosition(position,beforeStart,oldBefore,newBefore)
 val fragmentStart=(beforeStart.toLong()+newBefore).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
 val afterFragment=remapFragmentPosition(afterLeadingPause,fragmentStart,oldLength,newLength)
 val end=(fragmentStart.toLong()+newLength).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
 return remapFragmentPosition(afterFragment,end,oldAfter,newAfter)
}

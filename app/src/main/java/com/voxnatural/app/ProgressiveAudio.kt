package com.voxnatural.app

import java.io.File

internal class ProgressiveAudio(val directory:File, val voice:Int, val total:Int) {
 data class Fragment(val file:File,val start:Int,val length:Int)
 private val fragments=mutableListOf<Fragment>()
 val duration:Int get()=fragments.lastOrNull()?.let { it.start+it.length } ?: 0
 val available:Int get()=fragments.size

 fun refresh() {
  while(fragments.size<total) {
   val n=fragments.size
   val file=File(directory,"$n.wav")
   if(!File(directory,"$n.done").isFile) return
   val length=neuralWavDuration(file) ?: return
   if(length > Int.MAX_VALUE-duration) return
   fragments.add(Fragment(file,duration,length))
  }
 }

 private val chapters by lazy {
  runCatching {
   val map=org.json.JSONObject(File(directory,"chapters.json").readText())
   map.keys().asSequence().mapNotNull { key -> key.toIntOrNull()?.let { it to map.getString(key) } }
    .sortedBy { it.first }.toList()
  }.getOrDefault(emptyList())
 }
 fun chapter(index:Int)=chapters.lastOrNull { it.first<=index }?.second
 fun at(index:Int)=fragments.getOrNull(index)
 fun indexAt(position:Int):Int {
  val next=fragments.binarySearchBy(position) { it.start }
  return if(next>=0) next else (-next-2).coerceAtLeast(0)
 }

 fun canStart(index:Int) = available >= (index + 2).coerceAtMost(total)

 companion object {
  fun open(folder:File,voice:Int):ProgressiveAudio?=runCatching {
   val directory=latestNeuralParts(folder,voice)
   val total=File(directory,"progressive-count").readText().toInt()
   if(total !in 1..1_000_000) null else ProgressiveAudio(directory,voice,total)
  }.getOrNull()
 }
}

internal fun chapterHeading(text:String):String? {
 val line=text.trim().substringBefore('\n').trim()
 if(line.length>90) return null
 val pattern=Regex("^(?:capítulo|capitulo|parte|libro|prólogo|epílogo)(?:\\s+(?:[0-9]+|[IVXLCDM]+)\\b[^.!?]*|[ :—-][^.!?]*)?$",
  RegexOption.IGNORE_CASE)
 return line.takeIf(pattern::matches)
}

internal fun completedPosition(prefs:android.content.SharedPreferences,file:File):Int {
 val key=PlaybackService.positionKey(file)
 if(prefs.contains(key)) return prefs.getInt(key,0)
 val voice=file.nameWithoutExtension.removePrefix("audio-").toIntOrNull() ?: return 0
 val folder=file.parentFile ?: return 0
 val checkpoint=runCatching { File(folder,"completed-index-$voice").readText() }.getOrNull() ?: return 0
 return prefs.getInt("progressive:${folder.name}:$checkpoint",0)
}

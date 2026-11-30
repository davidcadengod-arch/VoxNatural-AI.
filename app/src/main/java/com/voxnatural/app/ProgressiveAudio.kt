package com.voxnatural.app

import java.io.File

internal class ProgressiveAudio(val directory:File, val voice:Int, val total:Int) {
 data class Fragment(val file:File,val start:Int,val length:Int,val precedingPauseMs:Long)
 private val fragments=mutableListOf<Fragment>()
 private val pauses by lazy {
  runCatching { File(directory,"progressive-pauses").readLines().map { it.toIntOrNull() ?: 0 } }
   .getOrDefault(emptyList())
 }
 private val adaptive by lazy { File(directory,ADAPTIVE_PAUSE_MARKER).isFile }
 val duration:Int get()=fragments.lastOrNull()?.let { it.start+it.length } ?: 0
 val available:Int get()=fragments.size

 fun refresh() {
  while(fragments.size<total) {
   val n=fragments.size
   val file=File(directory,"$n.wav")
   if(!File(directory,"$n.done").isFile) return
   val length=neuralWavDuration(file) ?: return
   if(length > Int.MAX_VALUE-duration) return
   val precedingPauseMs=if(n==0) 0L else fragments.last().let { previous ->
    previous.precedingPauseMs+joinPauseMs(pauses.getOrElse(n-1) { 0 }.coerceIn(0,10000),previous.file,file,adaptive)
   }
   fragments.add(Fragment(file,duration,length,precedingPauseMs))
  }
 }

 private val chapters by lazy { readChapterTitles(directory) }
 fun chapter(index:Int)=chapters.lastOrNull { it.first<=index }?.second
 fun chapterPositions(merged:Boolean=false):List<Pair<Int,String>> = chapters.mapNotNull { (index,title) ->
  at(index)?.let { fragment ->
   (if(merged) positionInMergedAudio(fragment.start) else fragment.start) to title
  }
 }
 fun at(index:Int)=fragments.getOrNull(index)
 fun indexAt(position:Int):Int {
  val next=fragments.binarySearchBy(position) { it.start }
  return if(next>=0) next else (-next-2).coerceAtLeast(0)
 }

 fun canStart(index:Int) = available >= (index + 2).coerceAtMost(total)

 fun positionInMergedAudio(position:Int):Int {
  val pauseMs=at(indexAt(position))?.precedingPauseMs ?: 0
  return (position.toLong()+pauseMs).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
 }

 companion object {
  fun open(folder:File,voice:Int):ProgressiveAudio?=runCatching {
   val directory=latestNeuralParts(folder,voice)
   val total=File(directory,"progressive-count").readText().toInt()
   if(total !in 1..1_000_000) null else ProgressiveAudio(directory,voice,total)
  }.getOrNull()
 }
}

internal fun readChapterTitles(directory:File):List<Pair<Int,String>> = runCatching {
 val map=org.json.JSONObject(File(directory,"chapters.json").readText())
 map.keys().asSequence().mapNotNull { key ->
  key.toIntOrNull()?.takeIf { it>=0 }?.let { it to map.getString(key) }
 }.sortedBy { it.first }.toList()
}.getOrDefault(emptyList())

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
 val positionKey="progressive:${folder.name}:$checkpoint"
 return prefs.getInt("$positionKey:merged",prefs.getInt(positionKey,0))
}

package com.voxnatural.app

internal data class DocumentNarration(
 val chunks:List<String>,
 val pauses:List<Int>,
 val chapters:Map<Int,String>
)

internal fun planNarration(text:String,index:List<PreparedChapter>,pronounce:(String)->String):DocumentNarration {
 val validIndex=index.takeIf { chapters ->
  chapters.isNotEmpty() && chapters.first().offset==0 &&
   chapters.all { it.offset in text.indices && it.title.isNotBlank() } &&
   chapters.zipWithNext().all { (a,b) -> a.offset<b.offset }
 }.orEmpty()
 if(validIndex.isEmpty()) {
  val (chunks,pauses)=segmentNeuralText(pronounce(text))
  val found=linkedMapOf<Int,String>()
  var previous:String?=null
  chunks.forEachIndexed { n,chunk ->
   val title=chapterHeading(chunk)
   if(title!=null && title!=previous) { found[n]=title;previous=title }
  }
  return DocumentNarration(chunks,pauses,found)
 }
 val chunks=mutableListOf<String>()
 val pauses=mutableListOf<Int>()
 val chapters=linkedMapOf<Int,String>()
 validIndex.forEachIndexed { i,chapter ->
  val end=validIndex.getOrNull(i+1)?.offset ?: text.length
  val section=pronounce(text.substring(chapter.offset,end)).trim()
  if(section.isNotBlank()) {
   chapters[chunks.size]=chapter.title
   val segment=segmentNeuralText(section)
   chunks.addAll(segment.chunks)
   pauses.addAll(segment.pauses)
   if(i<validIndex.lastIndex) pauses[pauses.lastIndex]=maxOf(pauses.last(),320)
  }
 }
 return DocumentNarration(chunks,pauses,chapters)
}

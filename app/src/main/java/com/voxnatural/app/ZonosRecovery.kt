package com.voxnatural.app

import java.io.File
import java.text.BreakIterator
import java.util.Locale

// The isolated Linux ARM64 pilot used the same 16-bit PCM deviation threshold.
private const val MIN_ZONOS_DEVIATION = 98
private const val ATTEMPTS = 3
private const val INITIAL_SEED = 724

internal class ZonosInvalidAudio(message:String):IllegalStateException(message)

internal fun usableZonosAudio(file:File):Boolean {
 val signal=neuralSignal(file) ?: return false
 return signal.deviation>=MIN_ZONOS_DEVIATION && signal.longestQuietMs<5000
}

internal fun recoverZonosSegment(
 text:String,
 out:File,
 checkActive:()->Unit,
 render:(String,File,Int)->Unit
) {
 val candidate=File(out.parentFile,"${out.name}.attempt")
 fun attempt(passage:String,target:File,initialSeed:Int):Boolean {
  repeat(ATTEMPTS) { trial ->
   checkActive()
   candidate.delete()
   val usable=try {
    render(passage,candidate,initialSeed+1000*trial)
    checkActive()
    usableZonosAudio(candidate)
   } catch(_:ZonosInvalidAudio) { false }
   if(usable) {
    checkActive()
    check(candidate.renameTo(target)) { "No se pudo guardar el fragmento ZONOS" }
    return true
   }
  }
  return false
 }

 val recovered=mutableListOf<File>()
 try {
  if(attempt(text,out,INITIAL_SEED)) return
  val sentences=zonosSentences(text)
  if(sentences.size>1) {
   for((index,sentence) in sentences.withIndex()) {
    val file=File(out.parentFile,"${out.name}.sentence-$index")
    recovered.add(file)
    if(!attempt(sentence,file,INITIAL_SEED+index)) break
    if(index==sentences.lastIndex) {
     val planned=narrationPauses(sentences,List(sentences.lastIndex) { 150 })
     mergePcmWav(recovered,out,effectivePauses(recovered,planned,adaptive=true),checkActive)
     return
    }
   }
  }
  throw ZonosInvalidAudio("ZONOS no pudo generar audio válido para este fragmento. Los anteriores se conservan.")
 } finally {
  candidate.delete()
  recovered.forEach { it.delete() }
 }
}

private fun zonosSentences(text:String):List<String> {
 val iterator=BreakIterator.getSentenceInstance(Locale.forLanguageTag("es"))
 iterator.setText(text)
 val sentences=mutableListOf<String>()
 var start=iterator.first()
 var end=iterator.next()
 while(end!=BreakIterator.DONE) {
  val next=text.substring(start,end).trim()
  if(next.isNotEmpty()) sentences.add(next)
  start=end
  end=iterator.next()
 }
 return sentences
}

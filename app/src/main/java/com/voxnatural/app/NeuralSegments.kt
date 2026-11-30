package com.voxnatural.app

import java.text.BreakIterator
import java.text.Normalizer
import java.util.Locale

private val clinicalUnit=Regex("^(?:mg|mL|g|L|kg|mcg|[µμ]g|mmHg|%)(?:\\b|\\s|$)")

internal data class NeuralSegments(val chunks: List<String>, val pauses: List<Int>)

internal fun segmentNeuralText(text: String, preferSentenceEnd:Boolean=false): NeuralSegments {
  val normalized=Normalizer.normalize(text,Normalizer.Form.NFC)
   .replace("\r\n","\n").replace('\r','\n').replace("\u00ad","").replace('\u00a0',' ')
  val chunks=mutableListOf<String>()
  val pauses=mutableListOf<Int>()
  val breaks=BreakIterator.getSentenceInstance(Locale("es"))
  fun emit(part:String,pause:Int){
   if(part.isNotBlank()){chunks.add(part.trim());pauses.add(pause)}
  }
  for(paragraph in normalized.split(Regex("\\n\\s*\\n|\\n(?=[ \t]*[—«“])"))){
   val clean=paragraph.replace(Regex("\\s+")," ").trim()
   if(clean.isEmpty())continue
   breaks.setText(clean)
   var begin=breaks.first()
   var finish=breaks.next()
   var pending=""
   while(finish!=BreakIterator.DONE){
    val sentence=clean.substring(begin,finish).trim()
    if(pending.isNotEmpty() && pending.length+sentence.length+1>260){
     emit(pending,if(preferSentenceEnd) 70 else 100);pending=""
    }
    pending=(pending+" "+sentence).trim()
    while(pending.length>260){
     val clause=(259 downTo if(preferSentenceEnd) 85 else 121).firstOrNull { index ->
      pending[index] in charArrayOf(';',':',',') &&
       pending.getOrNull(index+1)?.isWhitespace()==true
     } ?: -1
     var space=pending.lastIndexOf(' ',259)
     // Do not separate a short quantity from its unit when an earlier boundary exists.
     if(space>0 && pending[space-1].isDigit() && clinicalUnit.containsMatchIn(pending.substring(space+1))) {
      val alternative=pending.lastIndexOf(' ',space-1)
      if(alternative>0) space=alternative
     }
     var cut=if(clause>=0)clause+1 else if(space>0)space+1 else 260
     if(Character.isHighSurrogate(pending[cut-1]))cut--
     emit(pending.substring(0,cut),if(clause>=0)70 else 0)
     pending=pending.substring(cut).trim()
    }
    begin=finish;finish=breaks.next()
   }
   if(pending.isNotEmpty())emit(pending,240)
   else if(pauses.isNotEmpty())pauses[pauses.lastIndex]=240
  }
  require(chunks.isNotEmpty())
  return NeuralSegments(chunks, pauses)
}

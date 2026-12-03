package com.voxnatural.app

import java.text.Normalizer
import java.util.Locale

internal enum class ConversionMode(val label:String,val summary:String) {
 COMPATIBLE("Optimizado","Usa la segmentación compatible con una sola voz."),
 CONTINUOUS("Alta calidad","Mantiene un narrador y adapta el ritmo en diálogos con indicios explícitos."),
 CAST("Máxima calidad","Separa las intervenciones detectadas y aplica el reparto asignado con Kokoro o Supertonic.");

 companion object {
  fun read(value:String?)=entries.firstOrNull { it.name==value } ?: COMPATIBLE
 }
}

internal enum class DeliveryCue(val rate:Float) {
 NEUTRAL(1f), QUESTION(.98f), EMPHATIC(1.025f), HUSHED(.94f), GRIEF(.95f), TENSE(.965f), JOY(1f)
}

internal data class DialogueAttribution(val start:Int,val end:Int,val name:String?,val cue:DeliveryCue)

private const val NAME_WORD="[\\p{Lu}][\\p{Ll}\\p{M}]+"
private const val NAME="$NAME_WORD(?: $NAME_WORD)?"
private const val VERB="dijo|preguntó|respondió|replicó|exclamó|susurró|murmuró|sollozó|gritó|añadió|contestó"
private val tail=Regex("^\\s*(?:(?:[—–,]\\s*)?(?:($VERB) +($NAME)|($NAME) +($VERB)))(?=[\\s,.;¡!¿?—]|$)")
private val lead=Regex("(?:^|[.?!] +)($NAME) +($VERB):\\s*$")
private val scriptLine=Regex("^\\s*($NAME):[ \\t]+(?=\\S)")
private val ambiguousNames=setOf("nota","dosis","medicación","tratamiento","diagnóstico","advertencia","contraindicaciones",
 "paciente","médico","médica","terapia","indicación","resultado","control","laboratorio","evaluación","ficha","plan")
private val explicitQuote=Regex("«[^«»\\n]+»|“[^“”\\n]+”")
private val dashAttribution=Regex("\\s+[—–]\\s*(?=(?:(?:$NAME) +)?(?:$VERB)(?: +|$))")
private val inlineTurn=Regex("(?<=[.!?…])\\s+—(?=\\S)(?!(?:(?:$NAME) +)?(?:$VERB)(?: +|$))")
private val explicitFeeling=Regex("^\\s*(?:,\\s*)?(?:en voz baja|con miedo|con temor|con tristeza|entre lágrimas|con alegría)(?=[\\s,.!?;—]|$)",
 RegexOption.IGNORE_CASE)

internal fun speakerKey(name:String):String=Normalizer.normalize(name.trim(),Normalizer.Form.NFC).lowercase(Locale.ROOT)

private fun cue(verb:String?,speech:String,after:String=""):DeliveryCue {
 return when {
  verb in setOf("susurró","murmuró") || after.equals("en voz baja",true) -> DeliveryCue.HUSHED
  verb=="sollozó" || after.equals("con tristeza",true) || after.equals("entre lágrimas",true) -> DeliveryCue.GRIEF
  after.equals("con miedo",true) || after.equals("con temor",true) -> DeliveryCue.TENSE
  after.equals("con alegría",true) -> DeliveryCue.JOY
  verb in setOf("exclamó","gritó") || speech.trimEnd(' ','»','”').endsWith('!') -> DeliveryCue.EMPHATIC
  verb=="preguntó" || speech.trimEnd(' ','»','”').endsWith('?') -> DeliveryCue.QUESTION
  else -> DeliveryCue.NEUTRAL
 }
}

private fun acceptName(value:String?):String? =
 value?.takeIf { speakerKey(it) !in ambiguousNames }

private fun trailingFeeling(text:String,attribution:MatchResult?):String = attribution?.let {
 explicitFeeling.find(text.substring(it.range.last+1))?.value?.trim(' ',',')
}.orEmpty()

internal fun detectDialogues(text:String,script:Boolean=true):List<DialogueAttribution> {
 val findings=mutableListOf<DialogueAttribution>()
 val scripts=mutableListOf<DialogueAttribution>()
 var offset=0
 text.lineSequence().forEach { raw ->
  val line=raw.trimEnd('\r')
  if(line.length<=4096) {
   val first=line.indexOfFirst { !it.isWhitespace() }
   if(first>=0 && line[first]=='—') {
    val turns=listOf(first)+inlineTurn.findAll(line,first+1).map { it.range.last }.toList()+line.length
    turns.zipWithNext().forEach { (start,limit) ->
     val turn=line.substring(start,limit)
     val divider=dashAttribution.find(turn,1)
     val suffix=divider?.let { turn.substring(it.range.first) }.orEmpty()
     val matched=tail.find(suffix)
     val end=if(matched!=null) requireNotNull(divider).range.first else turn.trimEnd().length
     val name=acceptName(matched?.groups?.get(2)?.value ?: matched?.groups?.get(3)?.value)
     val verb=matched?.groups?.get(1)?.value ?: matched?.groups?.get(4)?.value
     findings.add(DialogueAttribution(offset+start,offset+start+end,name,
      cue(verb,turn.substring(0,end),trailingFeeling(suffix,matched))))
    }
   } else {
    explicitQuote.findAll(line).forEach { quote ->
     val before=lead.find(line.substring(0,quote.range.first))
     val suffix=line.substring(quote.range.last+1)
     val after=tail.find(suffix)
     val left=acceptName(before?.groups?.get(1)?.value)
     val right=acceptName(after?.groups?.get(2)?.value ?: after?.groups?.get(3)?.value)
     val name=if(left!=null && right!=null && speakerKey(left)!=speakerKey(right)) null else left ?: right
     val verb=after?.groups?.get(1)?.value ?: after?.groups?.get(4)?.value ?: before?.groups?.get(2)?.value
     findings.add(DialogueAttribution(offset+quote.range.first,offset+quote.range.last+1,name,
      cue(verb,quote.value,trailingFeeling(suffix,after))))
    }
    val label=scriptLine.find(line)
    val name=acceptName(label?.groups?.get(1)?.value)
    if(script && label!=null && name!=null && explicitQuote.find(line)==null) {
     val start=label.range.last+1
     scripts.add(DialogueAttribution(offset+start,offset+line.length,name,cue(null,line.substring(start))))
    }
   }
  }
  offset+=raw.length+1
 }
 // A lone heading does not identify a speaker. Require at least two different speakers and a repeated label.
 val labels=scripts.groupingBy { speakerKey(requireNotNull(it.name)) }.eachCount()
 if(labels.size>=2 && labels.values.any { it>=2 }) findings.addAll(scripts)
 return findings.sortedBy(DialogueAttribution::start)
}

internal fun detectedSpeakers(text:String):List<String> =
 detectDialogues(text).mapNotNull(DialogueAttribution::name).distinctBy(::speakerKey).sorted()

internal fun compatibleSpeaker(narrator:Int,speaker:Int):Boolean =
 narrator==speaker || (narrator in listOf(28,29,53) && speaker in listOf(28,29,53)) ||
  (narrator in listOf(200,205) && speaker in listOf(200,205))

internal data class ContextualPlan(
 val document:DocumentNarration,
 val speakers:List<Int>,
 val cues:List<DeliveryCue>
)

internal fun planContextualNarration(
 text:String,index:List<PreparedChapter>,pronounce:(String)->String,mode:ConversionMode,
 profile:NarrationProfile,voice:Int,assignments:Map<String,Int>
):ContextualPlan {
 if(mode==ConversionMode.COMPATIBLE || profile==NarrationProfile.MEDICAL || profile==NarrationProfile.ACADEMIC) {
  val old=planNarration(text,index,pronounce)
  return ContextualPlan(old,List(old.chunks.size) { voice },List(old.chunks.size) { DeliveryCue.NEUTRAL })
 }
 val spans=detectDialogues(text,script=mode==ConversionMode.CAST)
 val sections=index.takeIf { it.firstOrNull()?.offset==0 && it.all { chapter -> chapter.offset in text.indices } &&
  it.zipWithNext().all { (a,b)->a.offset<b.offset } }.orEmpty()
 val starts=sections.map { it.offset }.ifEmpty { listOf(0) }
 val chunks=mutableListOf<String>()
 val pauses=mutableListOf<Int>()
 val speakers=mutableListOf<Int>()
 val cues=mutableListOf<DeliveryCue>()
 val chapters=mutableMapOf<Int,String>()
 fun append(start:Int,end:Int,delivery:DeliveryCue,speaker:Int,softBoundary:Boolean) {
  val segment=pronounce(text.substring(start,end))
  if(segment.isBlank()) return
  if(chunks.isNotEmpty() && softBoundary && !text.substring(maxOf(0,start-4),start).contains("\n\n"))
   pauses[pauses.lastIndex]=minOf(pauses.last(),90)
  val (parts,gaps)=segmentNeuralText(segment,preferSentenceEnd=true)
  chunks.addAll(parts);pauses.addAll(gaps)
  speakers.addAll(List(parts.size) { speaker })
  cues.addAll(List(parts.size) { delivery })
 }
 var next=0
 starts.forEachIndexed { position,start ->
  val end=starts.getOrNull(position+1) ?: text.length
  sections.getOrNull(position)?.let { chapters[chunks.size]=it.title }
  var cursor=start
  while(next<spans.size && spans[next].start<end) {
   val span=spans[next++]
   if(span.start<cursor || span.end>end) continue
   val delivery=if(span.cue==DeliveryCue.JOY && (voice!=ZONOS_LAB_ID || span.name==null)) DeliveryCue.NEUTRAL else span.cue
   val assigned=span.name?.let(::speakerKey)?.let(assignments::get)?.takeIf { compatibleSpeaker(voice,it) }
   val split=if(mode==ConversionMode.CAST) span.name!=null || delivery!=DeliveryCue.NEUTRAL
    else delivery!=DeliveryCue.NEUTRAL
   if(!split) continue
   append(cursor,span.start,DeliveryCue.NEUTRAL,voice,true)
   append(span.start,span.end,delivery,if(mode==ConversionMode.CAST) assigned ?: voice else voice,true)
   cursor=span.end
  }
  append(cursor,end,DeliveryCue.NEUTRAL,voice,cursor>start)
  if(position<starts.lastIndex && pauses.isNotEmpty()) pauses[pauses.lastIndex]=maxOf(pauses.last(),320)
 }
 require(chunks.isNotEmpty())
 if(sections.isEmpty()) {
  var previous:String?=null
  chunks.forEachIndexed { i,chunk ->
   val heading=chapterHeading(chunk)
   if(heading!=null && heading!=previous) { chapters[i]=heading;previous=heading }
  }
 }
 return ContextualPlan(DocumentNarration(chunks,pauses,chapters),speakers,cues)
}

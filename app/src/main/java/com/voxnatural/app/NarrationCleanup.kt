package com.voxnatural.app

import java.io.File
import java.util.Locale
import org.json.JSONObject

internal data class CleanupChange(val kind:String,val before:String,val after:String)
internal data class CleanupSuggestion(val sourceHash:String,val text:String,val changes:List<CleanupChange>)

private val protectedText=Regex(
 """\p{N}|[\t±=<>%µμ]|\b(?:no|sin|nunca|ningún\w*|negativo|dosis|dosis máxima|mg|mcg|ml|mmhg|mmol|""" +
  """contraindic\w*|fármac\w*|medicament\w*|tratamiento|prescri\w*|diagnóstic\w*|síntom\w*|""" +
  """pacient\w*|clínic\w*|alerg\w*|riesgo|muestra|laboratorio|solución|infusión|comprimid\w*|figura|tabla)\b""",
 RegexOption.IGNORE_CASE
)
private val wideGap=Regex(" {3,}")
private val letterLine=Regex("[\\p{L}\\p{M} ]{8,90}")
private val editorialMarker=Regex(
 "^(?:revista|boletín|editorial|edición|copyright|derechos reservados|publicación|volumen)\\b",
 RegexOption.IGNORE_CASE
)

private fun protected(line:String):Boolean =
 protectedText.containsMatchIn(line) || wideGap.containsMatchIn(line) || line.trimStart().startsWith(listOf("—","-", "•","«"))

private fun String.startsWith(prefixes:List<String>)=prefixes.any { startsWith(it) }

internal fun suggestCleanup(text:String,pages:List<String> = emptyList()):Pair<String,List<CleanupChange>> {
 val changes=mutableListOf<CleanupChange>()
 // Boundary items must match literally, appear in the same margin, and be editorial metadata.
 val source=if(pages.size>=3) {
  val trimmed=pages.map { it.trim('\r','\n','\u000c').lines() }
  val minCount=(pages.size*3+3)/4
  fun normalized(line:String)=line.trim().lowercase(Locale.ROOT)
  fun recurring(lines:List<String>)=lines.filter { line ->
   letterLine.matches(line.trim()) && editorialMarker.containsMatchIn(line.trim()) && !protected(line)
  }.groupingBy(::normalized).eachCount().filterValues { it>=minCount }.keys
  val headers=recurring(trimmed.map { it.firstOrNull().orEmpty() })
  val footers=recurring(trimmed.map { it.lastOrNull().orEmpty() })
  trimmed.joinToString("\n\n") { page ->
   page.filterIndexed { index,line ->
    val remove=(index==0 && normalized(line) in headers) ||
     (index==page.lastIndex && normalized(line) in footers)
    if(remove) changes.add(CleanupChange("Margen editorial repetido",line,""))
    !remove
   }.joinToString("\n")
  }
 } else text
 val output=StringBuilder(source.length)
 val lines=source.lines()
 lines.forEachIndexed { i,line ->
  val next=lines.getOrNull(i+1)
  if(next==null) { output.append(line);return@forEachIndexed }
  val left=line.trimEnd()
  val right=next.trimStart()
  val sameParagraph=left.isNotBlank() && right.firstOrNull()?.isLowerCase()==true &&
   !protected(left) && !protected(right) && !line.startsWith(' ') && !next.startsWith(' ')
  val discretionary=sameParagraph && left.endsWith('\u00ad') && left.dropLast(1).lastOrNull()?.isLetter()==true
  val wrapped=sameParagraph && left.length>=60 &&
   left.lastOrNull()?.let { it.isLetter() || it==',' }==true
  when {
   discretionary -> {
    output.append(left.dropLast(1))
    changes.add(CleanupChange("Guion discrecional",line+"\n"+next,left.dropLast(1)+right))
   }
   wrapped -> {
    output.append(left).append(' ')
    changes.add(CleanupChange("Salto de maquetación",line+"\n"+next,"$left $right"))
   }
   else -> output.append(line).append('\n')
  }
 }
 return if(changes.isEmpty()) text to emptyList() else output.toString() to changes
}

internal fun cleanupSuggestion(book:LibraryBook):CleanupSuggestion {
 val source=File(book.folder,"text")
 val raw=source.readText()
 val pages=if(book.format=="PDF") DocumentText.pdfPages(File(book.folder,"original")) else emptyList()
 val (text,changes)=if(book.format=="EPUB") raw to emptyList() else suggestCleanup(raw,pages)
 return CleanupSuggestion(fragmentDigest(source),text,changes)
}

internal fun saveCleanup(folder:File,proposal:CleanupSuggestion) {
 require(proposal.changes.isNotEmpty() && proposal.text.isNotBlank() && proposal.text.length<=PREPARED_CHARS)
 require(fragmentDigest(File(folder,"text"))==proposal.sourceHash) { "El texto cambió mientras revisabas la propuesta" }
 atomicText(File(folder,"narration-cleanup.json"),JSONObject().put("source",proposal.sourceHash)
  .put("text",proposal.text).put("changes",proposal.changes.size).toString())
}

internal fun readCleanup(folder:File):String?=runCatching {
 val file=File(folder,"narration-cleanup.json")
 if(file.length() !in 1L..(48L*1024*1024)) return null
 val record=JSONObject(file.readText())
 if(record.getString("source")!=fragmentDigest(File(folder,"text"))) return null
 record.getString("text").takeIf { it.isNotBlank() && it.length<=PREPARED_CHARS }
}.getOrNull()

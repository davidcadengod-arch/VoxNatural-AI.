package com.voxnatural.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.Writer
import java.util.Locale
import java.util.zip.ZipException
import java.util.zip.ZipFile

internal object DocumentText {
 fun read(file:File,displayName:String)=prepare(file,displayName).text

 fun prepare(file:File,displayName:String):PreparedDocument {
  require(file.length() in 1..DOCUMENT_BYTES) { "El documento está vacío o es demasiado grande" }
  val document=when(displayName.substringAfterLast('.').lowercase(Locale.ROOT)) {
   "epub" -> EpubText.read(file)
   "pdf" -> PreparedDocument(readPdf(file))
   "docx" -> PreparedDocument(readWord(file))
   "txt" -> PreparedDocument(readText(file))
   else -> error("Formato no compatible")
  }
  require(document.text.length<=PREPARED_CHARS) { "El texto preparado supera el límite" }
  require(document.text.isNotBlank()) { "No se encontró texto digital" }
  return document
 }

 fun pdfPages(file:File):List<String> = extractPdf(file,"\u000c").split('\u000c').let { pages ->
  if(pages.lastOrNull().orEmpty().isBlank()) pages.dropLast(1) else pages
 }

 private fun readPdf(file:File):String=extractPdf(file)

 private fun extractPdf(file:File,separator:String?=null):String {
  val memory=MemoryUsageSetting.setupMixed(24L*1024*1024,256L*1024*1024)
  return PDDocument.load(file,memory).use { document ->
   require(!document.isEncrypted) { "PDF protegido no admitido" }
   require(document.numberOfPages<=5000) { "El PDF supera el límite de páginas" }
   val output=StringBuilder()
   val stripper=PDFTextStripper()
   if(separator!=null) stripper.pageEnd=separator
   stripper.writeText(document,object:Writer() {
    override fun write(buffer:CharArray,offset:Int,count:Int) {
     require(output.length+count<=PREPARED_CHARS) { "El texto preparado supera el límite" }
     output.append(buffer,offset,count)
    }
    override fun flush() = Unit
    override fun close() = Unit
   })
   output.toString()
  }
 }

 private fun readWord(file:File):String {
  val content=try {
   ZipFile(file).use { zip ->
    readArchiveMember(zip,zip.getEntry("word/document.xml") ?: error("DOCX inválido"),16*1024*1024)
   }
  } catch(_:ZipException) {
   error("DOCX inválido")
  }
  val output=StringBuilder()
  var inText=false
  parseBookXml(content) { p ->
   when(p.eventType) {
    XmlPullParser.START_TAG -> when(p.name) {
     "t" -> inText=true
     "tab" -> output.append('\t')
     "br" -> output.append('\n')
    }
    XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.ENTITY_REF ->
     if(inText) output.append(p.text)
    XmlPullParser.END_TAG -> when(p.name) {
     "t" -> inText=false
     "p" -> output.append('\n')
    }
   }
   require(output.length<=PREPARED_CHARS) { "El texto preparado supera el límite" }
  }
  return output.toString()
 }

 private fun readText(file:File):String {
  val bytes=file.inputStream().use { it.readBounded(PREPARED_CHARS*3+3) }
  val mark=bytes.take(2).map { it.toInt() and 255 }
  return when(mark) {
   listOf(255,254) -> bytes.copyOfRange(2,bytes.size).toString(Charsets.UTF_16LE)
   listOf(254,255) -> bytes.copyOfRange(2,bytes.size).toString(Charsets.UTF_16BE)
   else -> bytes.decodeToString(throwOnInvalidSequence=true).removePrefix("\uFEFF")
  }
 }
}

internal fun PreparedDocument.saveMetadata(folder:File) {
 title?.takeIf(String::isNotBlank)?.let { File(folder,"title").writeText(it) }
 author?.takeIf(String::isNotBlank)?.let { File(folder,"author").writeText(it) }
 language?.takeIf(String::isNotBlank)?.let { File(folder,"language").writeText(it) }
 if(chapters.isNotEmpty()) {
  val index=JSONArray()
  chapters.forEach { chapter -> index.put(JSONObject().put("title",chapter.title).put("offset",chapter.offset)) }
  File(folder,"document-chapters.json").writeText(index.toString())
 }
 cover?.let { data ->
  val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true }
  BitmapFactory.decodeByteArray(data,0,data.size,bounds)
  if(bounds.outWidth<=0 || bounds.outHeight<=0) return
  var sample=1
  while(maxOf(bounds.outWidth,bounds.outHeight).toLong()>720L*sample) sample*=2
  val bitmap=BitmapFactory.decodeByteArray(data,0,data.size,BitmapFactory.Options().apply { inSampleSize=sample }) ?: return
  try { File(folder,"cover.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) } }
  finally { bitmap.recycle() }
 }
}

internal fun preparedChapters(folder:File):List<PreparedChapter> = runCatching {
 val file=File(folder,"document-chapters.json")
 require(file.length() in 1..1024*1024L)
 val index=JSONArray(file.readText())
 List(index.length()) { n ->
  val chapter=index.getJSONObject(n)
  PreparedChapter(chapter.getString("title"),chapter.getInt("offset"))
 }
}.getOrDefault(emptyList())

package com.voxnatural.app

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.URI
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

internal const val DOCUMENT_BYTES = 128L * 1024 * 1024
private const val XML_BYTES = 8 * 1024 * 1024
private const val COVER_BYTES = 12 * 1024 * 1024
internal const val PREPARED_CHARS = 8 * 1024 * 1024

internal fun InputStream.readBounded(limit:Int):ByteArray {
 val out=ByteArrayOutputStream()
 val buffer=ByteArray(8192)
 while(true) {
  val count=read(buffer)
  if(count<0) break
  require(out.size()+count<=limit) { "Entrada de documento demasiado grande" }
  out.write(buffer,0,count)
 }
 return out.toByteArray()
}

internal fun readArchiveMember(zip:ZipFile,entry:ZipEntry,limit:Int):ByteArray {
 require(!entry.isDirectory && entry.size in 0..limit.toLong()) { "Entrada de documento demasiado grande" }
 return zip.getInputStream(entry).use { it.readBounded(limit) }
}

internal fun parseBookXml(bytes:ByteArray,visit:(XmlPullParser)->Unit) {
 val parser=Xml.newPullParser()
 parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES,true)
 parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false)
 ByteArrayInputStream(bytes).use { input ->
  parser.setInput(input,null)
  while(parser.nextToken()!=XmlPullParser.END_DOCUMENT) {
   require(parser.depth<=128) { "Estructura del documento demasiado profunda" }
   if(parser.eventType==XmlPullParser.DOCDECL) {
    // XHTML may declare a standard doctype. The parser never processes it.
    require(parser.text?.contains('[')!=true) { "DTD interna no admitida" }
   }
   if(parser.eventType==XmlPullParser.ENTITY_REF) {
    require(parser.text!=null) { "Entidad sin resolver en documento" }
   }
   visit(parser)
  }
 }
}

internal data class PreparedChapter(val title:String,val offset:Int)
internal data class PreparedDocument(
 val text:String,
 val title:String?=null,
 val author:String?=null,
 val language:String?=null,
 val chapters:List<PreparedChapter> = emptyList(),
 val cover:ByteArray?=null
)

internal object EpubText {
 private data class Item(val path:String,val mime:String,val properties:Set<String>)
 private val chapterTypes=setOf("application/xhtml+xml","text/html")
 private val coverTypes=setOf("image/png","image/jpeg","image/webp")
 private val blocks=setOf("p","div","article","section","h1","h2","h3","h4","h5","h6","li","blockquote","pre","tr","hr","dt","dd","figcaption")
 private val ignored=setOf("script","style","template","svg")

 fun read(file:File):PreparedDocument=try {
  readArchive(file)
 } catch(error:java.util.zip.ZipException) {
  throw IllegalArgumentException("Archivo EPUB ZIP dañado o con rutas no admitidas",error)
 } catch(error:org.xmlpull.v1.XmlPullParserException) {
  throw IllegalArgumentException("Estructura XML del EPUB inválida",error)
 }

 private fun readArchive(file:File):PreparedDocument=ZipFile(file).use { zip ->
  val index=linkedMapOf<String,ZipEntry>()
  var inflated=0L
  zip.entries().asSequence().forEach { entry ->
   require(index.size<8192 && safeArchiveName(entry.name)) { "Ruta o estructura EPUB inválida" }
   require(index.put(entry.name,entry)==null) { "El EPUB tiene una entrada duplicada" }
   require(entry.size in 0..(384L * 1024 * 1024)-inflated) { "El EPUB descomprimido es demasiado grande" }
   inflated+=entry.size
  }
  fun bytes(path:String,limit:Int=XML_BYTES)=readArchiveMember(zip,
   index[path] ?: error("Falta una entrada EPUB requerida"),limit)
  require(bytes("mimetype",64).toString(Charsets.US_ASCII)=="application/epub+zip") { "Formato EPUB inválido" }
  if(index.containsKey("META-INF/encryption.xml") || index.containsKey("META-INF/rights.xml")) {
   // EPUB fonts can be obfuscated without DRM. We do not need them to extract text.
   require(!index.containsKey("META-INF/rights.xml")) { "EPUB con derechos de acceso asociados no admitido" }
  }
  var opf:String?=null
  parseBookXml(bytes("META-INF/container.xml",64*1024)) { p ->
   if(p.eventType==XmlPullParser.START_TAG && p.name=="rootfile" && opf==null) opf=p.attribute("full-path")
  }
  val packagePath=opf?.takeIf(::safeArchiveName) ?: error("El EPUB no tiene un paquete válido")
  val manifest=mutableMapOf<String,Item>()
  val spine=mutableListOf<String>()
  val authors=mutableListOf<String>()
  var title:String?=null
  var language:String?=null
  var coverId:String?=null
  var metaDepth=-1
  var captureDepth=-1
  var field=""
  val captured=StringBuilder()
  parseBookXml(bytes(packagePath)) { p ->
   when(p.eventType) {
    XmlPullParser.START_TAG -> {
     if(p.name=="metadata") metaDepth=p.depth
     if(metaDepth>=0 && captureDepth<0 && p.name in setOf("title","creator","language")) {
      field=p.name;captureDepth=p.depth;captured.clear()
     }
     if(metaDepth>=0 && p.name=="meta" && p.attribute("name")=="cover") coverId=p.attribute("content")
     if(p.name=="item") {
      val id=p.attribute("id")
      val mime=p.attribute("media-type").orEmpty()
      val path=p.attribute("href")?.let { resolve(packagePath,it) }
      if(id!=null && path!=null) {
       val properties=p.attribute("properties").orEmpty().split(Regex("\\s+")).toSet()
       require(manifest.put(id,Item(path,mime,properties))==null) { "Identificador EPUB duplicado" }
      }
     }
     if(p.name=="itemref") p.attribute("idref")?.let(spine::add)
    }
    XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.ENTITY_REF ->
     if(captureDepth>=0 && captured.length<4096) captured.append(p.text.take(4096-captured.length))
    XmlPullParser.END_TAG -> {
     if(p.depth==captureDepth) {
      val value=captured.toString().trim().takeIf(String::isNotEmpty)
      when(field) {
       "title" -> if(title==null) title=value
       "creator" -> if(value!=null && authors.size<32) authors.add(value)
       "language" -> if(language==null) language=value
      }
      captureDepth=-1
     }
     if(p.depth==metaDepth) metaDepth=-1
    }
   }
  }
  require(spine.size in 1..2048) { "Orden de lectura EPUB inválido" }
  val files=spine.map { id ->
   val item=manifest[id] ?: error("Entrada de lectura EPUB inválida")
   require(item.mime in chapterTypes) { "El orden EPUB contiene elementos sin texto compatible" }
   item
  }
  val cover=manifest.values.firstOrNull { "cover-image" in it.properties } ?: manifest[coverId]
  val protected=mutableSetOf<String>()
  index["META-INF/encryption.xml"]?.let { entry ->
   parseBookXml(readArchiveMember(zip,entry,256*1024)) { p ->
    if(p.eventType==XmlPullParser.START_TAG && p.name=="CipherReference") {
     p.attribute("URI")?.let { protected.add(resolve("",it) ?: error("Cifrado EPUB no admitido")) }
    }
   }
  }
  require(files.none { it.path in protected }) { "EPUB con capítulos cifrados no admitido" }
  val toc=manifest.values.firstOrNull { "nav" in it.properties }
   ?.takeUnless { it.path in protected }?.let { item -> readNav(item.path,bytes(item.path)) }.orEmpty()
  val chapters=mutableListOf<PreparedChapter>()
  val text=StringBuilder()
  for(item in files) {
   val (heading,body)=readBody(bytes(item.path))
   if(body.isBlank()) continue
   require(text.length+body.length+2<=PREPARED_CHARS) { "El texto preparado supera el límite" }
   if(text.isNotEmpty()) text.append("\n\n")
   chapters.add(PreparedChapter(toc[item.path] ?: heading ?: "Sección ${chapters.size+1}",text.length))
   text.append(body)
  }
  val coverBytes=cover?.takeIf { it.mime in coverTypes && it.path !in protected }?.let {
   index[it.path]?.takeIf { entry -> entry.size in 1..COVER_BYTES.toLong() }
    ?.let { entry -> readArchiveMember(zip,entry,COVER_BYTES) }
  }
  PreparedDocument(text.toString(),title,authors.joinToString(", ").ifBlank { null },language,chapters,coverBytes)
 }

 private fun readBody(bytes:ByteArray):Pair<String?,String> {
  val raw=StringBuilder()
  var heading:String?=null
  var level=-1
  var ignoreDepth=-1
  var headingDepth=-1
  val headingText=StringBuilder()
  fun separate(delimiter:String) {
   if(raw.isNotEmpty() && raw.last()!='\n') raw.append(delimiter)
  }
  parseBookXml(bytes) { p ->
   when(p.eventType) {
    XmlPullParser.START_TAG -> {
     if(p.name=="body") level=p.depth
     if(level>=0 && ignoreDepth<0) {
      val name=p.name.lowercase()
      if(name in ignored) ignoreDepth=p.depth
      if(name in blocks || name=="br") separate("\n\n")
      if(name in setOf("td","th") && raw.isNotEmpty() && raw.last()!='\n') raw.append('\t')
      if(heading==null && headingDepth<0 && name in setOf("h1","h2","h3","h4","h5","h6")) {
       headingDepth=p.depth;headingText.clear()
      }
     }
    }
    XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.ENTITY_REF ->
     if(level>=0 && ignoreDepth<0) {
      val value=p.text.replace(Regex("[ \\t\\r\\n]+")," ")
      raw.append(value)
      if(headingDepth>=0 && headingText.length<240) headingText.append(value.take(240-headingText.length))
      require(raw.length<=PREPARED_CHARS) { "El capítulo EPUB supera el límite" }
     }
    XmlPullParser.END_TAG -> {
     if(p.depth==headingDepth) {
      heading=headingText.toString().trim().takeIf(String::isNotEmpty);headingDepth=-1
     }
     if(p.depth==ignoreDepth) ignoreDepth=-1
     if(level>=0 && ignoreDepth<0 && p.name.lowercase() in blocks) separate("\n\n")
     if(p.depth==level) level=-1
    }
   }
  }
  val body=raw.lines().map(String::trim).filter(String::isNotBlank).joinToString("\n\n")
  return heading to body
 }

 private fun readNav(path:String,content:ByteArray):Map<String,String> {
  val result=linkedMapOf<String,String>()
  var navDepth=-1
  var linkDepth=-1
  var target:String?=null
  val caption=StringBuilder()
  parseBookXml(content) { p ->
   when(p.eventType) {
    XmlPullParser.START_TAG -> {
     if(p.name=="nav" && (0 until p.attributeCount).any { i ->
       p.getAttributeName(i)=="type" && "toc" in p.getAttributeValue(i).split(' ')
      }) navDepth=p.depth
     if(navDepth>=0 && p.name=="a") {
      linkDepth=p.depth;caption.clear()
      target=p.attribute("href")?.let { resolve(path,it) }
     }
    }
    XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.ENTITY_REF ->
     if(linkDepth>=0 && caption.length<240) caption.append(p.text.take(240-caption.length))
    XmlPullParser.END_TAG -> {
     if(linkDepth==p.depth) {
      val value=caption.toString().trim()
      if(value.isNotBlank()) target?.let { result.putIfAbsent(it,value) }
      linkDepth=-1
     }
     if(navDepth==p.depth) navDepth=-1
    }
   }
  }
  return result
 }

 private fun resolve(base:String,reference:String):String?=runCatching {
  val uri=URI(reference.replace(" ","%20"))
  require(!uri.isAbsolute && uri.rawAuthority==null && uri.rawQuery==null)
  val path=uri.path
  require(path.isNotEmpty() && !path.startsWith('/') && '\\' !in path && '\u0000' !in path)
  val stack=base.substringBeforeLast('/',"").split('/').filter(String::isNotEmpty).toMutableList()
  for(part in path.split('/')) when(part) {
   "","." -> Unit
   ".." -> { require(stack.isNotEmpty());stack.removeAt(stack.lastIndex) }
   else -> { require(':' !in part);stack.add(part) }
  }
  stack.joinToString("/").takeIf(::safeArchiveName)
 }.getOrNull()

 private fun safeArchiveName(name:String):Boolean =
  name.length in 1..1024 && !name.startsWith('/') && name.none { it=='\\' || it==':' || it<' ' } &&
  name.trimEnd('/').split('/').none { it in setOf("",".","..") }

 private fun XmlPullParser.attribute(name:String):String?=getAttributeValue(null,name)
}

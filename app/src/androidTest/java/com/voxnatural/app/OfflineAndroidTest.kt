package com.voxnatural.app

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class OfflineAndroidTest {
 private val context = InstrumentationRegistry.getInstrumentation().targetContext

 private fun withFixture(extension: String, test: (File) -> Unit) {
  val file = File.createTempFile("vox-test-", ".$extension", context.cacheDir)
  try {
   test(file)
  } finally {
   file.delete()
  }
 }

 @Test fun readsPdfWithDigitalText() = withFixture("pdf") { file ->
  PDFBoxResourceLoader.init(context)
  val phrase = "El médico explicó la recuperación."
  PDDocument().use { pdf ->
   val page = PDPage()
   pdf.addPage(page)
   PDPageContentStream(pdf, page).use { stream ->
    stream.beginText()
    stream.setFont(PDType1Font.HELVETICA, 12f)
    stream.newLineAtOffset(40f, 700f)
    stream.showText(phrase)
    stream.endText()
   }
   pdf.save(file)
  }
  assertEquals(phrase, DocumentText.read(file, "informe.PDF").trim())
 }

 @Test fun readsDocxParagraphsAndTxtAccents() = withFixture("docx") { file ->
  ZipOutputStream(file.outputStream()).use { zip ->
   zip.putNextEntry(ZipEntry("word/document.xml"))
   zip.write(
    """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>
     <w:p><w:r><w:t>La niña</w:t><w:tab/><w:t>llegó.</w:t></w:r></w:p>
     <w:p><w:r><w:t>2,5 mg</w:t><w:br/><w:t>de medicación.</w:t></w:r></w:p>
     </w:body></w:document>""".toByteArray()
   )
   zip.closeEntry()
  }
  val expected = "La niña\tllegó.\n2,5 mg\nde medicación.\n"
  assertEquals(expected, DocumentText.read(file, "informe.docx"))
  file.writeText(expected)
  assertEquals(expected, DocumentText.read(file, "informe.txt"))
 }

 @Test fun rejectsCorruptDocumentsAndBlankText() = withFixture("bin") { file ->
  PDFBoxResourceLoader.init(context)
  file.writeText("Esto no es un PDF ni un DOCX.")
  assertThrows(Exception::class.java) { DocumentText.read(file, "corrupto.pdf") }
  assertThrows(IllegalStateException::class.java) { DocumentText.read(file, "corrupto.docx") }
  file.writeText(" \n\t")
  assertThrows(IllegalArgumentException::class.java) { DocumentText.read(file, "vacío.txt") }
 }

 @Suppress("DEPRECATION")
 @Test fun appDoesNotRequestInternetPermission() {
  val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
  assertFalse(info.requestedPermissions.orEmpty().contains(Manifest.permission.INTERNET))
 }

 private fun epub(file:File,extra:Map<String,String> = emptyMap()) {
  val entries=linkedMapOf(
   "mimetype" to "application/epub+zip",
   "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="OPS/book.opf"/></rootfiles></container>""",
   "OPS/book.opf" to """<package xmlns:dc="http://purl.org/dc/elements/1.1/">
     <metadata><dc:title>Atlas clínico</dc:title><dc:creator>Autora de prueba</dc:creator><dc:language>es-MX</dc:language></metadata>
     <manifest>
      <item id="rest" href="cap%20dos.xhtml" media-type="application/xhtml+xml"/>
      <item id="first" href="cap-uno.xhtml" media-type="application/xhtml+xml"/>
      <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
     </manifest>
     <spine><itemref idref="first"/><itemref idref="rest"/></spine></package>""",
   "OPS/cap-uno.xhtml" to """<html><body><h1>Consulta</h1><p>No tomó 2,5 mg &amp; descansó.</p><script>ignorar</script></body></html>""",
   "OPS/cap dos.xhtml" to """<html><body><p>Seguimiento. 5 %.</p><table><tr><td>Dosis</td><td>1 mL</td></tr></table></body></html>""",
   "OPS/nav.xhtml" to """<html xmlns:epub="http://www.idpf.org/2007/ops"><body>
     <nav epub:type="toc"><ol><li><a href="cap%20dos.xhtml#x">Visita posterior</a></li></ol></nav></body></html>"""
  )
  ZipOutputStream(file.outputStream()).use { zip ->
   (entries+extra).forEach { (name,content) ->
    zip.putNextEntry(ZipEntry(name))
    zip.write(content.toByteArray())
    zip.closeEntry()
   }
  }
 }

 @Test fun readsEpubInSpineOrderAndPreservesClinicalValues()=withFixture("epub") { file ->
  epub(file)
  val book=DocumentText.prepare(file,"archivo.epub")
  assertEquals("Atlas clínico",book.title)
  assertEquals("Autora de prueba",book.author)
  assertEquals("es-MX",book.language)
  assertEquals(listOf("Consulta","Visita posterior"),book.chapters.map { it.title })
  assertTrue(book.text.indexOf("No tomó 2,5 mg & descansó.") < book.chapters[1].offset)
  assertTrue(book.text.substring(book.chapters[1].offset).startsWith("Seguimiento. 5 %."))
  assertTrue(book.text.contains("Dosis\t1 mL"))
  assertFalse(book.text.contains("ignorar"))
 }

 @Test fun rejectsTraversalAndProtectedEpubs()=withFixture("epub") { file ->
  epub(file,mapOf("../escape.txt" to "fuga"))
  assertThrows(IllegalArgumentException::class.java) { DocumentText.prepare(file,"archivo.epub") }
  epub(file,mapOf("META-INF/rights.xml" to "<rights/>"))
  assertThrows(IllegalArgumentException::class.java) { DocumentText.prepare(file,"archivo.epub") }
  epub(file,mapOf("OPS/cap-uno.xhtml" to "<!DOCTYPE html [<!ENTITY x 'dato'>]><html><body>&x;</body></html>"))
  assertThrows(Exception::class.java) { DocumentText.prepare(file,"archivo.epub") }
 }

 @Test fun queuePersistsOrderWithoutDuplicatingJobs() {
  val queue=ConversionQueue(context)
  val first=java.util.UUID.randomUUID().toString()
  val second=java.util.UUID.randomUUID().toString()
  try {
   val entry=QueuedConversion(first,300,PocketMode.FAST,NarrationProfile.MEDICAL)
   assertTrue(queue.enqueue(entry))
   assertFalse(queue.enqueue(entry.copy(voice=28)))
   assertTrue(queue.enqueue(entry.copy(book=second)))
   assertTrue(queue.move(second,-1))
   assertTrue(queue.setPaused(first,true))
   val restored=ConversionQueue(context).entries().filter { it.book==first || it.book==second }
   assertEquals(listOf(second,first),restored.map { it.book })
   assertEquals(entry.copy(paused=true),restored.last())
  } finally {
   queue.remove(first)
   queue.remove(second)
  }
 }

 @Test fun documentPronunciationDoesNotOverrideAnotherDocument() {
  val book=java.util.UUID.randomUUID().toString()
  val other=java.util.UUID.randomUUID().toString()
  val pronunciation=Pronunciation(context)
  val original="No administrar 0,25 mg."
  try {
   pronunciation.save("mg","miligramos",book)
   assertEquals("No administrar 0,25 miligramos.",Pronunciation(context).apply(original,book))
   assertEquals(original,Pronunciation(context).apply(original,other))
  } finally { pronunciation.save("mg","",book) }
 }

 @Test fun synthesizesKokoro() = synthesize(28)
 @Test fun synthesizesPiper() = synthesize(100)
 @Test fun synthesizesPocket() = synthesize(300)
 @Test fun synthesizesSupertonic() = synthesize(200)

 private fun synthesize(sid: Int) = withFixture("wav") { wav ->
  val text = "¿La niña recibió 2,5 miligramos? ¡Sí! El médico explicó la recuperación."
  NeuralVoice(context, sid).use { voice -> voice.generate(text, wav) }
  assertTrue("Invalid PCM generated by voice $sid", validNeuralWav(wav))
  assertPlayable(wav)
  withFixture("mp3") { mp3 ->
   Mp3Encoder.encode(wav, mp3)
   assertTrue("Empty MP3 generated from voice $sid", mp3.length() > 1024)
   assertPlayable(mp3)
  }
 }

 private fun assertPlayable(file: File) {
  val player = MediaPlayer()
  try {
   player.setDataSource(file.absolutePath)
   player.prepare()
   assertTrue("Audio must be at least one second: ${file.extension}", player.duration >= 1000)
  } finally {
   player.release()
  }
 }
}

class InstalledStorageTest {
 @Test fun recordsActualApkAndExtractedModelBytes() {
  val context=InstrumentationRegistry.getInstrumentation().targetContext
  val inventory=StorageInventory.read(context)
  assertTrue(inventory.apk>0)
  assertTrue(inventory.embeddedModels>0)
  if(preferBundledModel(context.packageName,extractionReady=false)) assertEquals(0L,inventory.extractedModels)
  else assertTrue(inventory.extractedModels>0)
  assertTrue(inventory.required in 1..MAX_INSTALLED_BYTES)
  File(context.filesDir,"qa-storage.txt").writeText(inventory.evidence())
 }
}

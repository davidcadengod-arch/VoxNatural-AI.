package com.voxnatural.app

import android.content.Context
import java.io.File
import java.util.zip.ZipFile

internal const val MAX_INSTALLED_BYTES = 4_500_000_000L

internal data class InstalledStorage(
 val apk:Long, val embeddedModels:Long, val extractedModels:Long, val nativeLibraries:Long,
 val support:Long, val cache:Long, val documents:Long, val audio:Long, val free:Long
) {
 val required get() = apk + extractedModels + nativeLibraries + support + cache
 fun evidence() = """
  apk_bytes=$apk
  model_assets_in_apk_bytes=$embeddedModels
  extracted_models_bytes=$extractedModels
  native_libraries_outside_apk_bytes=$nativeLibraries
  support_bytes=$support
  cache_bytes=$cache
  library_documents_bytes=$documents
  library_audio_bytes=$audio
  required_bytes=$required
  remaining_storage_bytes=$free
  limit_bytes=$MAX_INSTALLED_BYTES
 """.trimIndent()
}

internal object StorageInventory {
 private val modelNames = setOf("kokoro","piper","pocket","supertonic")
 private val modelDir = Regex("(kokoro|piper|pocket|supertonic|zonos-lab)-(?:unam-)?v[0-9]+(?:\\.staging)?")

 private fun apkFiles(context:Context) = with(context.applicationInfo) {
  (listOf(sourceDir) + splitSourceDirs.orEmpty()).map(::File).distinctBy { it.canonicalPath }
 }

 private fun size(root:File):Long {
  if(root.absoluteFile!=root.canonicalFile) return 0
  if(root.isFile) return root.length()
  return root.listFiles()?.sumOf(::size) ?: 0
 }

 fun read(context:Context):InstalledStorage {
  val info=context.applicationInfo
  val root=File(info.dataDir).canonicalFile
  val files=context.filesDir.canonicalFile
  val native=File(info.nativeLibraryDir).canonicalFile
  val cache=context.cacheDir.canonicalFile
  val apks=apkFiles(context)
  val embedded=apks.sumOf { file -> ZipFile(file).use { zip ->
   zip.entries().asSequence().filter { !it.isDirectory && it.name.substringAfter("assets/","").substringBefore('/') in modelNames }
    .sumOf { it.compressedSize.coerceAtLeast(0) }
  } }
  val extracted=files.listFiles().orEmpty().filter { modelDir.matches(it.name) }.sumOf(::size)
  val user=File(files,"library").listFiles().orEmpty().filter { it.isDirectory && bookIdPattern.matches(it.name) }
  fun isAudio(file:File)=file.name.startsWith("audio") || file.name.startsWith("parts") || file.name.startsWith("neural-parts") || file.name.startsWith("completed-index")
  val audio=user.sumOf { it.listFiles().orEmpty().filter(::isAudio).sumOf(::size) }
  val documents=user.sumOf { it.listFiles().orEmpty().filterNot(::isAudio).sumOf(::size) }
  val support=files.listFiles().orEmpty().filter { it.name!="library" && !modelDir.matches(it.name) }.sumOf(::size) +
   root.listFiles().orEmpty().filter { it!=files && it!=native && it!=cache }.sumOf(::size)
  return InstalledStorage(apks.sumOf(File::length),embedded,extracted,size(native),support,size(cache),
   documents,audio,files.usableSpace)
 }

 fun requireExtractionSpace(context:Context,asset:String) {
  require(asset in modelNames)
  val prefix="assets/$asset/"
  val unpacked=apkFiles(context).sumOf { file -> ZipFile(file).use { zip ->
   zip.entries().asSequence().filter { !it.isDirectory && it.name.startsWith(prefix) }
    .sumOf { it.size.coerceAtLeast(0) }
  } }
  require(unpacked>0) { "El paquete no contiene el motor solicitado" }
  val current=read(context)
  require(unpacked <= MAX_INSTALLED_BYTES-current.required) { "El motor excedería el límite de 4.500.000.000 bytes instalados" }
  require(unpacked < current.free) { "Espacio insuficiente para preparar el motor" }
 }
}

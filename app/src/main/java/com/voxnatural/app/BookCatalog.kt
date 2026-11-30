package com.voxnatural.app

import android.content.Context
import java.io.File
import java.util.Locale

internal data class Narrator(val id: Int, val name: String, val engine: String, val details: String) {
 val label get() = if (name == engine) name else "$name · $engine"
}

internal val narrators = listOf(
 Narrator(28, "Dora", "Kokoro", "Voz en español"),
 Narrator(29, "Alex", "Kokoro", "Voz en español"),
 Narrator(53, "Santa", "Kokoro", "Voz en español"),
 Narrator(100, "DaveFX", "Piper", "Voz de España"),
 Narrator(200, "F1", "Supertonic", "Estilo F1 · español"),
 Narrator(205, "M1", "Supertonic", "Estilo M1 · español"),
 Narrator(300, "PocketTTS", "PocketTTS", "Referencia Alex o WAV propio"),
 Narrator(-1, "Español local", "Android", "Voz instalada en el dispositivo")
)
internal const val DEFAULT_NARRATOR = 300
internal val neuralNarrators get() = narrators.filter { it.id >= 0 }
private val zonosLabNarrator=Narrator(ZONOS_LAB_ID,"ZONOS3 Mini","ZONOS","Piloto en español · cadencia nativa")
internal fun narrator(id: Int?) = if(id==ZONOS_LAB_ID) zonosLabNarrator else narrators.find { it.id == id }
internal fun availableNarrators(context:Context):List<Narrator> =
 if(ZonosExperiment.available(context)) neuralNarrators+zonosLabNarrator+narrators.last() else narrators

internal data class BookAudio(val narratorId: Int?, val files: List<File>) {
 val playable get() = files.first()
 val label get() = narrator(narratorId)?.label ?: "Grabación anterior"
}

internal data class LibraryBook(val folder: File, val filename: String, val title: String, val author: String) {
 val id get() = folder.name
 val importedAt get() = File(folder, "name").lastModified()
 val format get() = filename.substringAfterLast('.', "").uppercase(Locale.ROOT)
 val recordings get() = bookRecordings(folder)
}

internal fun libraryBook(folder: File): LibraryBook? = runCatching {
 val filename = File(folder, "name").readText().takeIf(String::isNotBlank) ?: return null
 fun field(key: String, fallback: String) =
  File(folder, key).takeIf(File::isFile)?.readText()?.takeIf(String::isNotBlank) ?: fallback
 LibraryBook(folder, filename, field("title", filename.substringBeforeLast('.')),
  field("author", "Autor desconocido"))
}.getOrNull()

internal fun booksIn(folder: File): List<LibraryBook> = folder.listFiles().orEmpty()
 .filter(File::isDirectory).mapNotNull(::libraryBook).sortedWith(
  compareByDescending<LibraryBook> { it.importedAt }.thenBy { it.id })

internal fun bookRecordings(folder:File):List<BookAudio> {
 if(!RecordingReplacement.recoverIfNeeded(folder)) return emptyList()
 return folder.listFiles().orEmpty()
 .filter { it.isFile && it.length() > 0 && audioName.matches(it.name) }
 .groupBy { audioName.matchEntire(it.name)?.groupValues?.get(1)?.toIntOrNull() }
 .map { (id, files) -> BookAudio(id, files.sortedBy { it.extension != "mp3" }) }
 .sortedByDescending { recording -> recording.files.maxOf(File::lastModified) }
}

private val audioName = Regex("audio(?:-(-?[0-9]+))?\\.(?:mp3|wav)")

internal fun neuralParts(folder: File, id: Int): File =
 File(folder, "neural-parts-$id-${if (USES_ESPEAK_DATA) "v7" else "unam-v1"}")

internal fun checkpointFor(base: File, signature: String): File {
 val original = File(base, "signature").takeIf(File::isFile)?.readText()
 return if(original.isNullOrEmpty() || original==signature) base
 else File(base.parentFile, "${base.name}-$signature")
}

internal fun latestNeuralParts(folder: File, id: Int) = indexedNeuralParts(folder,id,"parts-index")
internal fun completedNeuralParts(folder: File,id:Int) = indexedNeuralParts(folder,id,"completed-index")

private fun indexedNeuralParts(folder:File,id:Int,index:String):File {
 val base=neuralParts(folder,id)
 val recorded=File(folder,"$index-$id").takeIf(File::isFile)?.readText()
 return if(recorded!=null && (recorded==base.name ||
   recorded.startsWith("${base.name}-") && recorded.substringAfterLast('-').matches(Regex("[0-9a-f]{64}"))))
  File(folder,recorded) else base
}

internal val bookIdPattern=Regex("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")

/** Retire only app-owned runtime downloads. Prepared texts and legacy links live in library/. */
internal fun retireTranslationAssets(filesDir:File) {
 val directory=File(filesDir.canonicalFile,"translation")
 if(!directory.isDirectory || directory.canonicalFile!=directory.absoluteFile) return
 directory.listFiles()?.forEach { file ->
  if((file.name=="qwen2.5-q4.gguf" || file.name.matches(Regex("qwen-import-[0-9]+\\.tmp"))) &&
   file.isFile && file.canonicalFile==file.absoluteFile) file.delete()
 }
}

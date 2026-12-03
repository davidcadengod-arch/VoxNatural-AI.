package com.voxnatural.app

import java.io.File
import java.io.IOException
import java.nio.file.Files
import org.json.JSONArray

/**
 * Encoders finish before any recording is replaced. If publication is interrupted,
 * replay the backups before opening files in this book.
 */
internal object RecordingReplacement {
 private const val PENDING=".recording-replacement"
 private val safeName=Regex("audio-[0-9]+\\.(?:wav|mp3)|neural-parts-[0-9]+-(?:v7|unam-v1)(?:-[a-f0-9]{64})?/[0-9]+\\.(?:wav|done)")

 fun stage(book:File):File = synchronized(this) {
  restore(book)
  val directory=File(book,PENDING)
  require(directory.mkdir()) { "No se pudo preparar el reemplazo" }
  directory
 }

 fun publish(book:File,staged:File,files:List<Pair<File,File>>) = synchronized(this) {
  require(staged==File(book,PENDING) && files.size==4)
  val root=book.canonicalFile.toPath()
  val targets=files.map { (fresh,target) ->
   require(fresh.isFile)
   root.relativize(target.canonicalFile.toPath()).toString().also { require(safeName.matches(it)) }
  }
  require(targets.distinct().size==files.size)
  files.forEachIndexed { index,(_,target) ->
   if(target.isFile) preserve(target,File(staged,"backup-$index"))
  }
  val journal=File(staged,"targets.json")
  atomicText(journal,JSONArray(targets).toString())
  try {
   files.forEach { (fresh,target) -> check(fresh.renameTo(target)) { "No se pudo confirmar el reemplazo" } }
   check(journal.delete()) { "No se pudo confirmar el reemplazo completo" }
  } catch(error:Exception) {
   restore(book)
   throw error
  }
 }

 fun restore(book:File) = synchronized(this) {
  val staged=File(book,PENDING)
  val journal=File(staged,"targets.json")
  if(journal.isFile) {
   require(journal.length()<=4096L)
   val list=JSONArray(journal.readText())
   require(list.length()==4)
   val targets=List(list.length()) { index ->
    val name=list.getString(index)
    require(safeName.matches(name))
    val target=File(book,name).canonicalFile
    require(target.toPath().startsWith(book.canonicalFile.toPath()))
    target
   }
   targets.forEachIndexed { index,target ->
    val backup=File(staged,"backup-$index")
    if(backup.isFile) {
     val replacement=File(staged,"restore-$index")
     replacement.delete()
     preserve(backup,replacement)
     check(replacement.renameTo(target)) { "No se pudo restaurar la grabación anterior" }
    } else check(!target.exists() || target.delete()) { "No se pudo restaurar la grabación anterior" }
   }
   check(journal.delete()) { "No se pudo cerrar la recuperación" }
  }
  if(staged.exists()) staged.deleteRecursively()
 }

 fun recoverIfNeeded(book:File):Boolean {
  if(!File(File(book,PENDING),"targets.json").isFile) return true
  if(ConversionJobs.activeBook==book.name) return false
  return runCatching { restore(book) }.isSuccess
 }

 fun cleanUnpublished(staged:File) {
  if(!File(staged,"targets.json").exists()) staged.deleteRecursively()
 }

 private fun preserve(source:File,destination:File) {
  try { Files.createLink(destination.toPath(),source.toPath()) }
  catch(_:IOException) { source.copyTo(destination) }
  catch(_:UnsupportedOperationException) { source.copyTo(destination) }
 }
}

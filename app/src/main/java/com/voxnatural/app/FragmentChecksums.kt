package com.voxnatural.app

import java.io.File
import java.security.MessageDigest

internal fun fragmentDigest(file:File):String {
 val digest=MessageDigest.getInstance("SHA-256")
 file.inputStream().buffered().use { source ->
  val buffer=ByteArray(64*1024)
  while(true) {
   val count=source.read(buffer)
   if(count<0) break
   digest.update(buffer,0,count)
  }
 }
 return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
}

internal fun reusableFragment(file:File,marker:File):Boolean = runCatching {
 if(marker.length() !in 1..80 || !validNeuralWav(file)) return false
 val saved=marker.readText().trim()
 saved=="ok" || saved.matches(Regex("[a-f0-9]{64}")) && saved==fragmentDigest(file)
}.getOrDefault(false)

internal fun publishFragment(candidate:File,target:File,marker:File) {
 require(validNeuralWav(candidate)) { "No se pudo verificar el fragmento" }
 val signature=fragmentDigest(candidate)
 val staged=File(marker.parentFile,marker.name+".tmp")
 try {
  staged.writeText(signature)
  require(candidate.renameTo(target)) { "No se pudo confirmar el fragmento WAV" }
  require(staged.renameTo(marker)) { "No se pudo confirmar la huella del fragmento" }
 } finally { staged.delete() }
}

internal fun reuseFragment(previous:File,previousMarker:File,target:File,marker:File):Boolean {
 if(!reusableFragment(previous,previousMarker)) return false
 val staged=File(target.parentFile,target.name+".reuse.tmp")
 return try {
  staged.delete()
  runCatching { java.nio.file.Files.createLink(staged.toPath(),previous.toPath()) }
   .onFailure { previous.copyTo(staged,overwrite=true) }
  publishFragment(staged,target,marker)
  true
 } finally { staged.delete() }
}

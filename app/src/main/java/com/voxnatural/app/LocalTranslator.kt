package com.voxnatural.app

import android.content.Context
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

internal object TranslationModel {
 const val SIZE=1117320736L
 const val SHA256="6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e"
 const val URL="https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/91cad51170dc346986eccefdc2dd33a9da36ead9/qwen2.5-1.5b-instruct-q4_k_m.gguf"
 fun file(context:Context)=File(context.filesDir,"translation/qwen2.5-q4.gguf")
 fun install(context:Context,input:InputStream) {
  val destination=file(context)
  require(destination.parentFile?.mkdirs()==true || destination.parentFile?.isDirectory==true)
  val staged=File.createTempFile("qwen-import-", ".tmp",destination.parentFile)
  try {
   val hash=MessageDigest.getInstance("SHA-256")
   var bytes=0L
   staged.outputStream().buffered().use { out ->
    val buffer=ByteArray(128*1024)
    while(true) {
     val count=input.read(buffer)
     if(count<0) break
     bytes+=count
     require(bytes<=SIZE) { "El archivo no es el modelo de traducción compatible" }
     hash.update(buffer,0,count)
     out.write(buffer,0,count)
    }
   }
   val actual=hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
   require(bytes==SIZE && actual==SHA256) { "La huella del modelo no coincide con la edición verificada" }
   require(staged.renameTo(destination)) { "No se pudo instalar el modelo" }
  } finally { staged.delete() }
 }
}

internal class LocalTranslator(model:File):AutoCloseable {
 private var handle=nativeOpen(model.absolutePath.encodeToByteArray())
 fun translate(system:String,text:String):String =
  nativeTranslate(handle,system.encodeToByteArray(),text.encodeToByteArray()).decodeToString(throwOnInvalidSequence=true).trim()
   .also { require(it.isNotEmpty()) { "El modelo devolvió un segmento vacío" } }
 @Synchronized fun cancel() { if(handle!=0L) nativeCancel(handle) }
 @Synchronized override fun close() { if(handle!=0L) { nativeClose(handle);handle=0 } }
 private external fun nativeOpen(path:ByteArray):Long
 private external fun nativeTranslate(handle:Long,system:ByteArray,text:ByteArray):ByteArray
 private external fun nativeCancel(handle:Long)
 private external fun nativeClose(handle:Long)
 companion object { init { System.loadLibrary("voxtranslate") } }
}

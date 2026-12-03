package com.voxnatural.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal data class QueuedConversion(
 val book:String, val voice:Int, val pocket:PocketMode, val narration:NarrationProfile, val paused:Boolean=false,
 val mode:ConversionMode=ConversionMode.COMPATIBLE
)

internal class ConversionQueue(context:Context) {
 private val prefs=context.getSharedPreferences("conversion-queue",Context.MODE_PRIVATE)

 fun entries()=synchronized(monitor) { read() }

 private fun read():List<QueuedConversion> {
  val items=JSONArray(prefs.getString("entries","[]"))
  return (0 until items.length()).map { index ->
   val item=items.getJSONObject(index)
   QueuedConversion(item.getString("book"),item.getInt("voice"),PocketMode.read(item.optString("pocket")),
    NarrationProfile.read(item.optString("narration")),item.optBoolean("paused"),ConversionMode.read(item.optString("mode")))
  }
 }
 private fun update(transform:(List<QueuedConversion>)->List<QueuedConversion>):Boolean=synchronized(monitor) {
  val before=read()
  val after=transform(before)
  if(after==before) return false
  val items=JSONArray()
  after.forEach { entry ->
   items.put(JSONObject().put("book",entry.book).put("voice",entry.voice).put("pocket",entry.pocket.name)
    .put("narration",entry.narration.name).put("paused",entry.paused).put("mode",entry.mode.name))
  }
  check(prefs.edit().putString("entries",items.toString()).commit()) { "No se pudo guardar la cola" }
  true
 }

 fun enqueue(entry:QueuedConversion)=update { entries ->
  require(bookIdPattern.matches(entry.book))
  if(entries.any { it.book==entry.book }) entries else entries + entry
 }
 fun remove(book:String)=update { entries -> entries.filterNot { it.book==book } }
 fun setPaused(book:String,paused:Boolean)=update { entries ->
  entries.map { if(it.book==book) it.copy(paused=paused) else it }
 }
 fun move(book:String,offset:Int)=update { entries ->
  val index=entries.indexOfFirst { it.book==book }
  val target=index+offset
  if(index<0 || target !in entries.indices) entries else entries.toMutableList().apply {
   add(target,removeAt(index))
  }
 }

 companion object {
  private val monitor=Any()
 }
}

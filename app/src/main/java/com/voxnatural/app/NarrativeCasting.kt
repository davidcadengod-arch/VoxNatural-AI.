package com.voxnatural.app

import android.content.Context
import org.json.JSONObject

internal class NarrativeCasting(context:Context) {
 private val storage=context.getSharedPreferences("narrative-casting",Context.MODE_PRIVATE)

 private fun key(book:String,narrator:Int):String {
  require(bookIdPattern.matches(book))
  return "$book:${narrator(narrator)?.engine ?: narrator.toString()}"
 }

 fun read(book:String,narrator:Int):Map<String,Int> = runCatching {
  val values=JSONObject(storage.getString(key(book,narrator),"{}").orEmpty())
  values.keys().asSequence().associateWith(values::getInt)
   .filterValues { compatibleSpeaker(narrator,it) }
 }.getOrDefault(emptyMap())

 fun assign(book:String,narrator:Int,name:String,speaker:Int) {
  require(compatibleSpeaker(narrator,speaker))
  val entries=read(book,narrator).toMutableMap()
  val character=speakerKey(name)
  if(speaker==narrator) entries.remove(character) else entries[character]=speaker
  check(storage.edit().putString(key(book,narrator),JSONObject(entries).toString()).commit()) {
   "No se pudo guardar el reparto"
  }
 }
}

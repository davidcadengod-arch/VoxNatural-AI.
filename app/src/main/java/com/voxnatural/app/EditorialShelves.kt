package com.voxnatural.app

import android.content.SharedPreferences
import org.json.JSONObject

internal data class EditorialShelf(val name: String, val color: Int = 0, val icon: Int = 0)

internal class EditorialShelves(private val prefs: SharedPreferences) {
 private val styleKey = "editorialShelves"
 private fun styles() = runCatching { JSONObject(prefs.getString(styleKey,null) ?: "{}") }.getOrDefault(JSONObject())
 fun assignment(book: LibraryBook) = prefs.getString("collection:${book.id}",null)
 fun style(name: String): EditorialShelf {
  val style = styles().optJSONObject(name)
  return EditorialShelf(name,style?.optInt("color") ?: 0,style?.optInt("icon") ?: 0)
 }
 fun list(books: List<LibraryBook>):List<EditorialShelf> {
  val names=styles().keys().asSequence().toSet()+books.mapNotNull(::assignment)
  return names.sortedWith(String.CASE_INSENSITIVE_ORDER).map(::style)
 }
 fun save(value: EditorialShelf, original: String?, books: List<LibraryBook>) {
  val json=styles()
  val editor=prefs.edit()
  if(original!=null && original!=value.name) {
   json.remove(original)
   books.filter { assignment(it)==original }.forEach { editor.putString("collection:${it.id}",value.name) }
  }
  json.put(value.name,JSONObject().put("color",value.color).put("icon",value.icon))
  editor.putString(styleKey,json.toString()).apply()
 }
 fun assign(book: LibraryBook, name: String?) {
  val editor=prefs.edit()
  if(name==null) editor.remove("collection:${book.id}") else editor.putString("collection:${book.id}",name)
  editor.apply()
 }
}

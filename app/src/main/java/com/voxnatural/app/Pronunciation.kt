package com.voxnatural.app

import android.content.Context
import org.json.JSONObject

class Pronunciation(context:Context) {
 private val prefs=context.getSharedPreferences("pronunciation",Context.MODE_PRIVATE)

 private fun key(book:String?)=if(book==null) "rules" else {
  require(bookIdPattern.matches(book))
  "rules:$book"
 }

 fun entries(book:String?=null):JSONObject=JSONObject(prefs.getString(key(book),"{}") ?: "{}")

 fun save(word:String,spoken:String,book:String?=null) {
  require(word.isNotBlank() && word.length<=120 && spoken.length<=180) { "Revisa la longitud de la regla" }
  require(spoken.isBlank() || preservesClinicalTokens(word,spoken)) { "Conserva las cifras, unidades y negaciones de la regla" }
  val entries=entries(book)
  if(spoken.isBlank()) entries.remove(word) else entries.put(word,spoken)
  check(prefs.edit().putString(key(book),entries.toString()).commit()) { "No se pudo guardar la regla" }
 }

 fun apply(text:String,book:String?=null):String {
  val rules=entries()
  if(book!=null) {
   val local=entries(book)
   local.keys().forEach { rules.put(it,local.getString(it)) }
  }
  val keys=rules.keys().asSequence().filter { it.isNotBlank() }.sortedByDescending(String::length).toList()
  if(keys.isEmpty()) return text
  val alternatives=keys.joinToString("|",transform=Regex::escape)
  val pattern=Regex("(?<![\\p{L}\\p{N}])(?:$alternatives)(?![\\p{L}\\p{N}])")
  return pattern.replace(text) { rules.optString(it.value,it.value) }
 }
}

private val dosageNumber=Regex("[+−-]?[\\p{Nd}]+(?:[.,:/][\\p{Nd}]+)*(?:\\s?%)?")
private val negation=Regex("(?<![\\p{L}])(?:no|sin|nunca|jamás|ningún|ninguna|ni)(?![\\p{L}])",RegexOption.IGNORE_CASE)
private val metricUnits=mapOf("mg" to "miligramos?", "g" to "gramos?", "mL" to "mililitros?",
 "L" to "litros?", "µg" to "microgramos?", "μg" to "microgramos?", "mcg" to "microgramos?")
private fun tokens(regex:Regex,text:String)=regex.findAll(text).map { it.value.lowercase().replace(" ","") }.toList()

internal fun preservesClinicalTokens(original:String,spoken:String):Boolean {
 if(tokens(dosageNumber,original)!=tokens(dosageNumber,spoken) || tokens(negation,original)!=tokens(negation,spoken)) return false
 return metricUnits.all { (short,full) ->
  val key="(?<![\\p{L}])${Regex.escape(short)}(?![\\p{L}])"
  val occurrences=Regex(key).findAll(original).count()
  if(occurrences==0) true else {
   val expanded=Regex("(?<![\\p{L}])(?:${Regex.escape(short)}|$full)(?![\\p{L}])",RegexOption.IGNORE_CASE)
   expanded.findAll(spoken).count()==occurrences
  }
 }
}

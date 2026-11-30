package com.voxnatural.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal data class PlannedFragment(val text:String,val speaker:Int,val cue:DeliveryCue)
internal data class FragmentPlan(val fragments:List<PlannedFragment>,val profile:NarrationProfile,val pocket:PocketMode)

internal fun jsonPlan(parts:List<PlannedFragment>):JSONArray=JSONArray().apply {
 parts.forEach { put(JSONArray(listOf(it.text,it.speaker,it.cue.name))) }
}

internal fun writePlan(folder:File,parts:List<PlannedFragment>,job:BookConversion) {
 val record=JSONObject().put("parts",jsonPlan(parts)).put("profile",job.narration.name).put("pocket",job.pocketMode.name)
 atomicText(File(folder,"narration-plan.json"),record.toString())
}

internal fun readPlan(folder:File,narrator:Int):FragmentPlan?=runCatching {
 val stored=File(folder,"narration-plan.json")
 if(!stored.isFile) return null
 require(stored.length()<=64L*1024*1024)
 val json=JSONObject(stored.readText())
 val parts=json.getJSONArray("parts")
 val parsed=List(parts.length()) { index ->
  val part=parts.getJSONArray(index)
  val speaker=part.getInt(1)
  require(compatibleSpeaker(narrator,speaker))
  PlannedFragment(part.getString(0),speaker,DeliveryCue.valueOf(part.getString(2)))
 }
 FragmentPlan(parsed,NarrationProfile.read(json.optString("profile")),PocketMode.read(json.optString("pocket")))
}.getOrNull()

internal fun readFragmentTexts(file:File):List<String>?=runCatching {
 require(file.length() in 2..(64*1024*1024))
 val stored=JSONArray(file.readText())
 List(stored.length(),stored::getString)
}.getOrNull()

internal fun readPlannedFragments(folder:File,narrator:Int):List<PlannedFragment>?=
 if(File(folder,"narration-plan.json").isFile) readPlan(folder,narrator)?.fragments
 else readFragmentTexts(File(folder,"chunks.json"))?.map { PlannedFragment(it,narrator,DeliveryCue.NEUTRAL) }

internal fun atomicText(file:File,text:String) {
 val temporary=File.createTempFile(".publish-",null,file.parentFile)
 try {
  temporary.outputStream().use { output -> output.write(text.toByteArray(Charsets.UTF_8));output.fd.sync() }
  check(temporary.renameTo(file)) { "No se pudo guardar ${file.name}" }
 } finally { temporary.delete() }
}

package com.voxnatural.app

import org.junit.Assert.*
import org.junit.Test

class ContextualNarrationTest {
 @Test fun attributesOnlyExplicitSpeakersWithoutDroppingTheirDialogueOrNarration() {
  val text="La puerta se abrió.\n—Sigue conmigo —dijo Ana con miedo.\n—Ya voy —susurró Lucía."
  val mapped=mapOf("ana" to 29,"lucía" to 53)
  val cast=planContextualNarration(text,emptyList(),{ it },ConversionMode.CAST,NarrationProfile.LITERARY,28,mapped)
  assertEquals(listOf("Ana","Lucía"),detectedSpeakers(text))
  assertEquals(text.replace('\n',' '),cast.document.chunks.joinToString(" "))
  assertTrue(cast.speakers.zip(cast.cues).contains(29 to DeliveryCue.TENSE))
  assertTrue(cast.speakers.zip(cast.cues).contains(53 to DeliveryCue.HUSHED))
  assertEquals(28,cast.speakers.last())
 }

 @Test fun contextualModeKeepsTheNarratorAndMedicalUsesCompatibleCadence() {
  val text="—No se administraron 2,5 mg —respondió Elena.\n—¿Hay que repetirlo? —preguntó Ana."
  val mapped=mapOf("ana" to 29)
  val usual=planNarration(text,emptyList()) { it }
  val reading=planContextualNarration(text,emptyList(),{ it },ConversionMode.COMPATIBLE,NarrationProfile.LITERARY,28,mapped)
  val continuous=planContextualNarration(text,emptyList(),{ it },ConversionMode.CONTINUOUS,NarrationProfile.LITERARY,28,mapped)
  val medical=planContextualNarration(text,emptyList(),{ it },ConversionMode.CAST,NarrationProfile.MEDICAL,28,mapped)
  assertEquals(usual,reading.document)
  assertNotEquals(reading.document,continuous.document)
  assertTrue(continuous.speakers.all { it==28 })
  assertEquals(usual,medical.document)
  assertTrue(medical.cues.all { it==DeliveryCue.NEUTRAL })
 }

 @Test fun findsRepeatedScriptLabelsButIgnoresMedicalFieldsAndAmbiguousQuotes() {
  val text="Dosis: 10 mg\nPaciente: María\nAna: ¿Vienes?\nLucía: Ahora voy.\nAna: Te espero."
  assertEquals(listOf("Ana","Lucía"),detectedSpeakers(text))
  assertNull(detectDialogues("Ana dijo: «Ven ahora», respondió Luisa.").single().name)
  assertNull(detectDialogues("—¿Qué pasó?").single().name)
  assertFalse(compatibleSpeaker(28,200))
  assertFalse(compatibleSpeaker(300,29))
 }

 @Test fun distinguishesDashTurnsOnOneLineAndReadsAnExplicitQuotedCue() {
  val text="—¿Te acuerdas? —preguntó Mateo. —Sí —dijo Alma—. ¿Todavía se ve? —¡Claro!"
  val turns=detectDialogues(text)
  assertEquals(listOf("Mateo","Alma",null),turns.map { it.name })
  assertEquals(listOf("—¿Te acuerdas?","—Sí","—¡Claro!"),turns.map { text.substring(it.start,it.end) })
  val plan=planContextualNarration(text,emptyList(),{ it },ConversionMode.CAST,NarrationProfile.LITERARY,28,
   mapOf("mateo" to 29,"alma" to 53))
  assertEquals(text,plan.document.chunks.joinToString(" "))
  assertEquals(DeliveryCue.GRIEF,detectDialogues("«Regresaré», dijo Alma entre lágrimas.").single().cue)
 }

 @Test fun mapsExplicitJoyOnlyForTheSupportedEngine() {
  val text="«Regresaré», dijo Alma con alegría.\nAna dijo: «Llegué», respondió Luisa con alegría."
  fun plan(voice:Int)=planContextualNarration(text,emptyList(),{ it },ConversionMode.CONTINUOUS,NarrationProfile.LITERARY,voice,emptyMap())
  val zonos=plan(ZONOS_LAB_ID)
  assertEquals(1,zonos.cues.count { it==DeliveryCue.JOY })
  assertEquals("«Regresaré»",zonos.document.chunks[zonos.cues.indexOf(DeliveryCue.JOY)])
  assertEquals(text.filterNot(Char::isWhitespace),zonos.document.chunks.joinToString("").filterNot(Char::isWhitespace))
  assertFalse(plan(300).cues.contains(DeliveryCue.JOY))
 }
}

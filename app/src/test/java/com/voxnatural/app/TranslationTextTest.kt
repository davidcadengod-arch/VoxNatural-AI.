package com.voxnatural.app

import org.junit.Assert.*
import org.junit.Test

class TranslationTextTest {
 @Test fun languageSelectionDistinguishesScripts() {
  assertEquals(SourceLanguage.EN,SourceLanguage.detect("The first chapter"))
  assertEquals(SourceLanguage.JA,SourceLanguage.detect("日本語の小説です"))
  assertEquals(SourceLanguage.ZH,SourceLanguage.detect("安娜送来了药"))
  assertEquals(SourceLanguage.KO,SourceLanguage.detect("약을 가져왔다"))
  assertEquals(SourceLanguage.AUTO,SourceLanguage.detect("123 ..."))
 }
 @Test fun preservesStructureWhenSegmentsAreReassembled() {
  val source="   Chapter I\r\n\r\n"+"A fairly long sentence. ".repeat(35)+"🙂 끝.\n  "
  val pieces=splitForTranslation(source,55)
  assertTrue(pieces.all { it.content.length<=55 })
  assertEquals(source,pieces.joinToString("") { it.output(it.content) })
  assertTrue(pieces.size>4)
  assertTrue(pieces.none { it.content.lastOrNull()?.let(Character::isHighSurrogate)==true })
 }
 @Test fun reportsOnlyRecognizableChapterHeadings() {
  val parts=splitForTranslation("Chapter 1 — Arrival\nThis is chapter 2 of the diary.\n第三章 旅途\n")
  assertEquals(listOf(0,2),translationChapterStarts(parts))
 }
 @Test fun warnsAboutChangedOrMissingWrittenNumbers() {
  assertFalse(hasDifferentWrittenNumbers("At 12:00 take 2.5 mg", "Toma 2,5 mg a las 12:00"))
  assertTrue(hasDifferentWrittenNumbers("At 12:00", "A las 24:00"))
  assertTrue(hasDifferentWrittenNumbers("25 km and 14 L", "25 kilómetros"))
 }
}

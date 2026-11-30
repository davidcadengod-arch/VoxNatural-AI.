package com.voxnatural.app

import org.junit.Assert.*
import org.junit.Test

class NarrationCleanupTest {
 @Test fun onlyRepeatedEditorialMarginsAreExcluded() {
  val pages=(1..4).map { index ->
   "Editorial Sendero\nHoja $index\nNo administrar 2,5 mg si hay contraindicación.\n" +
    "Na     Cl\nDerechos reservados"
  }
  val original=pages.joinToString("\n\n")
  val (clean,changes)=suggestCleanup(original,pages)
  assertEquals(8,changes.size)
  assertFalse(clean.contains("Editorial Sendero"))
  assertFalse(clean.contains("Derechos reservados"))
  assertEquals(4,Regex("No administrar").findAll(clean).count())
  pages.indices.forEach { assertTrue(clean.contains("Hoja ${it+1}")) }
  assertTrue(clean.contains("Na     Cl"))
 }

 @Test fun protectsHyphenatedWordsTablesAndNegations() {
  val original="El relato describe una caminata extensa por los senderos del bosque\n" +
   "mientras el sol cae detrás de las montañas.\n" +
   "El tratamiento no debe suspenderse después de recibir la indicación\n" +
   "ni antes de hablar con su médico.\n" +
   "dulce-\namargo\nli\u00ad\nbro\nMg\tDosis"
  val (clean,changes)=suggestCleanup(original)
  assertEquals(2,changes.size)
  assertTrue(clean.contains("bosque mientras"))
  assertTrue(clean.contains("indicación\nni"))
  assertTrue(clean.contains("dulce-\namargo"))
  assertTrue(clean.contains("\nlibro\n"))
  assertTrue(clean.contains("Mg\tDosis"))
 }
}

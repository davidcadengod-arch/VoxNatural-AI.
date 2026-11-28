package com.voxnatural.app

import org.junit.Assert.assertEquals
import org.junit.Test

class NarrationPausesTest {
 @Test fun preservesContinuousAndParagraphJoinsAndAccentsDialogueTurns() {
  val chunks=listOf("¿Dónde?", "—Aquí.", "Continuó.", "Y añadió…", "Al final.", "Terminó.")
  assertEquals(listOf(210,0,240,195,100,240),
   narrationPauses(chunks,listOf(100,0,240,100,100,240)))
 }
}

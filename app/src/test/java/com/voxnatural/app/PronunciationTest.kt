package com.voxnatural.app

import org.junit.Assert.*
import org.junit.Test

class PronunciationTest {
 @Test fun preservesDosageSignDecimalAndNegation() {
  assertTrue(preservesClinicalTokens("No usar 0,25 mg", "No usar 0,25 miligramos"))
  assertFalse(preservesClinicalTokens("No usar 0,25 mg", "Usar 0,25 miligramos"))
  assertFalse(preservesClinicalTokens("Usar 0,25 mg", "Usar 0,5 miligramos"))
  assertFalse(preservesClinicalTokens("Usar 0,25 mg", "Usar 0,25 gramos"))
  assertFalse(preservesClinicalTokens("Variación −0,25 %", "Variación 0,25 %"))
  assertTrue(preservesClinicalTokens("amoxicilina", "amoksicilina"))
 }
}

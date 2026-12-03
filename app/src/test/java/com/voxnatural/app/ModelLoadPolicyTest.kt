package com.voxnatural.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ModelLoadPolicyTest {
 @Test fun usesBundledModelsForFreshIntegralInstallsAndRespectsExistingCopies() {
  assertEquals(!USES_ESPEAK_DATA,preferBundledModel(INTEGRAL_PACKAGE,extractionReady=false))
  assertFalse(preferBundledModel(INTEGRAL_PACKAGE,extractionReady=true))
  assertFalse(preferBundledModel("com.voxnatural.app",extractionReady=false))
 }
}

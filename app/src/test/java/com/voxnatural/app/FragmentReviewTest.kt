package com.voxnatural.app

import org.junit.Assert.assertEquals
import org.junit.Test

class FragmentReviewTest {
 @Test fun remapsPositionsInsideAndAfterTheReplacement() {
  assertEquals(500,remapFragmentPosition(500,1000,1200,1800))
  assertEquals(1900,remapFragmentPosition(1600,1000,1200,1800))
  assertEquals(2800,remapFragmentPosition(2200,1000,1200,1800))
  assertEquals(2600,remapFragmentPosition(3500,1000,1200,300))
  assertEquals(Int.MAX_VALUE,remapFragmentPosition(Int.MAX_VALUE,500,5,10))
 }
}

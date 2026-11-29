package com.voxnatural.app

import org.junit.Assert.*
import org.junit.Test

class NightConversionTest {
 @Test fun overnightWindowWrapsAtMidnight() {
  val policy=NightConversion(22,7)
  assertFalse(policy.inWindow(21))
  assertTrue(policy.inWindow(22))
  assertTrue(policy.inWindow(0))
  assertTrue(policy.inWindow(6))
  assertFalse(policy.inWindow(7))
 }
 @Test fun daytimeWindowHasExclusiveEnd() {
  val policy=NightConversion(2,5)
  assertTrue(policy.inWindow(2))
  assertFalse(policy.inWindow(5))
  assertFalse(policy.inWindow(23))
 }
}

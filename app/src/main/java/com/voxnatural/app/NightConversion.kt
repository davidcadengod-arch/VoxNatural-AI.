package com.voxnatural.app

import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import java.time.LocalTime

internal data class NightConversion(
 val startHour:Int=22,val endHour:Int=7,val chargeOnly:Boolean=true
) {
 init { require(startHour in 0..23 && endHour in 0..23 && startHour!=endHour) }

 fun inWindow(hour:Int):Boolean=if(startHour<endHour) hour in startHour until endHour
  else hour>=startHour || hour<endHour

 fun canRun(context:Context):Boolean {
  if(!inWindow(LocalTime.now().hour)) return false
  val battery=context.getSystemService(BatteryManager::class.java)
  if(chargeOnly && !battery.isCharging) return false
  val level=battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
  if(!battery.isCharging && level in 0..24) return false
  val power=context.getSystemService(PowerManager::class.java)
  return Build.VERSION.SDK_INT<29 || power.currentThermalStatus<PowerManager.THERMAL_STATUS_SEVERE
 }

 fun save(context:Context) {
  val editor=context.getSharedPreferences("night-conversion",Context.MODE_PRIVATE).edit()
  check(editor.putInt("start",startHour).putInt("end",endHour).putBoolean("charging",chargeOnly).commit())
 }

 companion object {
  fun read(context:Context):NightConversion {
   val prefs=context.getSharedPreferences("night-conversion",Context.MODE_PRIVATE)
   return runCatching { NightConversion(prefs.getInt("start",22),prefs.getInt("end",7),prefs.getBoolean("charging",true)) }
    .getOrDefault(NightConversion())
  }
 }
}

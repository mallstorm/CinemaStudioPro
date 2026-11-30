package com.mallstorm.cinemastudio

import android.content.Intent
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.*
import org.junit.Test

class LightingPersistenceTest {
    @Test fun lightControlsSurviveActivityRecreation() {
        val instrument=InstrumentationRegistry.getInstrumentation()
        val context=instrument.targetContext
        val device=UiDevice.getInstance(instrument)
        listOf(android.Manifest.permission.CAMERA,android.Manifest.permission.RECORD_AUDIO).forEach {
            instrument.uiAutomation.grantRuntimePermission(context.packageName,it)
        }
        ProjectStore(context).use {store->
            val project=store.create("Сохранение света","Шоу")
            context.getSharedPreferences("workspace",0).edit().putString("project",project.id).commit()
            ActivityScenario.launch<MainActivity>(Intent(context,MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)).use {scenario->
                requireNotNull(device.wait(Until.findObject(By.text("CAM")),20_000)).click()
                requireNotNull(device.wait(Until.findObject(By.desc("Параметры записи")),20_000)).click()
                requireNotNull(device.wait(Until.findObject(By.text("Схема света")),20_000)).click()
                setProgress("Мощность",75f)
                setProgress("Температура",6200f)
                val preferences=context.getSharedPreferences("lighting_${project.id}",0)
                val deadline=System.nanoTime()+10_000_000_000L
                while(preferences.getInt("temp0",0)!=6200 && System.nanoTime()<deadline)Thread.sleep(100)
                assertEquals(75,preferences.getInt("power0",0))
                assertEquals(6200,preferences.getInt("temp0",0))
                scenario.recreate()
                assertNotNull(device.wait(Until.findObject(By.text("75%")),20_000))
                assertNotNull(device.wait(Until.findObject(By.text("6200 K")),20_000))
            }
        }
    }
    private fun setProgress(label:String,value:Float) {
        val automation=InstrumentationRegistry.getInstrumentation().uiAutomation
        val deadline=System.nanoTime()+15_000_000_000L
        while(System.nanoTime()<deadline) {
            val node=find(automation.rootInActiveWindow,label)
            if(node!=null && node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,
                    Bundle().apply {putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,value)}))return
            Thread.sleep(100)
        }
        error("Недоступен регулятор $label")
    }
    private fun find(node:AccessibilityNodeInfo?,label:String):AccessibilityNodeInfo? {
        if(node==null)return null
        if(node.contentDescription?.toString()==label && node.rangeInfo!=null)return node
        for(i in 0 until node.childCount)find(node.getChild(i),label)?.let {return it}
        return null
    }
}

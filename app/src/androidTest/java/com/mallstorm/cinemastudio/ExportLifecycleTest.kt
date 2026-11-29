package com.mallstorm.cinemastudio

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ExportLifecycleTest {
    @Test fun cancelRunningExportRemovesTemporaryFileAndPreservesSources() {
        val instrument=InstrumentationRegistry.getInstrumentation()
        val context=instrument.targetContext
        val device=UiDevice.getInstance(instrument)
        ProjectStore(context).use {store->
            val project=store.openControlProject()
            val originals=store.takes(project.id).associate {it.id to File(it.path).readBytes()}
            context.getSharedPreferences("workspace",0).edit().putString("project",project.id).commit()
            StudioSettings.prefs(context,project.id).edit().putInt("export_size",720).commit()
            ActivityScenario.launch<MainActivity>(Intent(context,MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)).use {
                requireNotNull(device.wait(Until.findObject(By.text("ЭКСПОРТ")),20_000)).click()
                clickScrolling(device,"Экспорт MP4")
                val deadline=System.nanoTime()+30_000_000_000L
                var job:ExportJob?=null
                while(job==null && System.nanoTime()<deadline){
                    job=store.exportJobs(project.id).lastOrNull {it.state=="exporting"}
                    if(job==null)Thread.sleep(100)
                }
                val running=requireNotNull(job){"Экспорт не начался"}
                clickScrolling(device,"Отменить")
                val cancelled=System.nanoTime()+10_000_000_000L
                while(store.exportJobs(project.id).single {it.id==running.id}.state!="cancelled" && System.nanoTime()<cancelled)Thread.sleep(100)
                val ended=store.exportJobs(project.id).single {it.id==running.id}
                assertEquals("cancelled",ended.state)
                assertNull(ended.uri)
                assertFalse(File(ended.file).exists())
                store.takes(project.id).forEach {source->assertArrayEquals(originals.getValue(source.id),File(source.path).readBytes())}
            }
        }
    }
    private fun clickScrolling(device:UiDevice,text:String) {
        val deadline=System.nanoTime()+30_000_000_000L
        while(System.nanoTime()<deadline) {
            try {
                val button=device.findObject(By.text(text))
                if(button!=null && button.visibleBounds.height()>0){button.click();return}
                device.findObjects(By.scrollable(true)).lastOrNull()?.scroll(Direction.DOWN,.7f)
            }catch(_:androidx.test.uiautomator.StaleObjectException){ /* Retry after a Compose update. */ }
            Thread.sleep(100)
        }
        error("Недоступна команда $text")
    }
}

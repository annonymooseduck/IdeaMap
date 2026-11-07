package com.hinz.ideamap.render

import android.content.Intent
import android.view.WindowManager
import android.webkit.WebView
import android.widget.Button
import android.widget.TextView
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.R
import com.hinz.ideamap.data.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MindMapActivityTest {
    private fun awaitStatus(scenario: ActivityScenario<MindMapActivity>, prefix: String) {
        val until = System.currentTimeMillis() + 25_000
        var text = ""
        while (System.currentTimeMillis() < until) {
            scenario.onActivity { activity ->
                assertTrue(activity.findViewById<Button>(R.id.map_back).isShown)
                text = activity.findViewById<TextView>(R.id.map_status).text.toString()
            }
            if (text.startsWith(prefix)) return
            if (text.startsWith("MAP_")) break
            Thread.sleep(100)
        }
        fail("Expected $prefix; actual status: $text")
    }
    @Test fun cachedMapHasNativeControlsSurvivesRecreationAndAllowsScreenshots() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as IdeaMapApp
        app.ready.await()
        val db = Room.databaseBuilder(context, IdeaMapDatabase::class.java, "ideamap.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8).build()
        val id = "map-host-test-" + UUID.randomUUID()
        val json = """{"title":"Garden","summary":"A fictional garden.","nodes":[{"id":"n1","label":"Garden","detail":"Fictional example","tier":0,"parent_id":null,"tags":[],"source_quote":"garden"}],"cross_links":[],"gaps":[],"suggested_layout":"mind_map"}"""
        try {
            db.syntheticTests().insert(SyntheticTest(id,"host-test","A garden", "test-only",System.currentTimeMillis(),"SUCCEEDED",json))
            ActivityScenario.launch<MindMapActivity>(Intent(context,MindMapActivity::class.java).putExtra(MindMapActivity.TEST_ID,id)).use { scenario ->
                awaitStatus(scenario,"Offline map")
                scenario.onActivity { activity ->
                    assertEquals(0, activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE)
                    val web = activity.findViewById<WebView>(R.id.map_web)
                    assertTrue(web.height > 200); assertTrue(web.settings.blockNetworkLoads)
                    activity.findViewById<Button>(R.id.map_json).performClick()
                }
                awaitStatus(scenario,"Saved JSON")
                scenario.onActivity { it.findViewById<Button>(R.id.map_reload).performClick() }
                awaitStatus(scenario,"Offline map")
                val changed=CompletableDeferred<String>()
                scenario.onActivity { activity ->
                    activity.findViewById<WebView>(R.id.map_web).evaluateJavascript("document.getElementById('layout').value='tiers'; document.getElementById('layout').dispatchEvent(new Event('change')); 'changed';") { changed.complete(it) }
                }
                withTimeout(5000){changed.await()}
                val until=System.currentTimeMillis()+5000
                val preferences=app.getSharedPreferences("map-views",0)
                while(System.currentTimeMillis()<until && preferences.all.none{(key,value)->key.startsWith("test:$id:") && value.toString().contains("\"layout\":\"tiers\"")})Thread.sleep(50)
                assertTrue(preferences.all.any{(key,value)->key.startsWith("test:$id:") && value.toString().contains("\"layout\":\"tiers\"")})
                scenario.recreate()
                awaitStatus(scenario,"Offline map")
                val restored=CompletableDeferred<String>()
                scenario.onActivity { activity -> activity.findViewById<WebView>(R.id.map_web).evaluateJavascript("window.ideaMap.viewState().layout"){restored.complete(it)} }
                assertEquals("\"tiers\"",withTimeout(5000){restored.await()})
            }
        } finally { db.syntheticTests().delete(id); db.close() }
    }
    @Test fun missingResultStillShowsBackAndNativeError() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        ActivityScenario.launch<MindMapActivity>(Intent(context,MindMapActivity::class.java).putExtra(MindMapActivity.TEST_ID,"missing-"+UUID.randomUUID())).use {
            awaitStatus(it,"MAP_DATA")
        }
    }
}

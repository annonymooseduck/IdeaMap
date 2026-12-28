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
        val db = Room.databaseBuilder(context, IdeaMapDatabase::class.java, "ideamap.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11).build()
        val id = "map-host-test-" + UUID.randomUUID()
        val json = """{"title":"Garden","summary":"A fictional garden.","nodes":[{"id":"n1","label":"Garden","detail":"Fictional example","tier":0,"parent_id":null,"tags":[],"source_quote":"garden"},{"id":"n2","label":"Chairs","detail":"Bring chairs","tier":1,"parent_id":"n1","tags":[],"source_quote":"garden"},{"id":"n3","label":"Watering","detail":"Assign a volunteer","tier":1,"parent_id":"n1","tags":[],"source_quote":"garden"}],"cross_links":[{"from":"n2","to":"n3","relation":"coordinate","confidence":"low"}],"gaps":[],"suggested_layout":"mind_map"}"""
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
                suspend fun js(code: String): String {
                    val result = CompletableDeferred<String>()
                    scenario.onActivity { activity -> activity.findViewById<WebView>(R.id.map_web).evaluateJavascript(code) { result.complete(it) } }
                    return withTimeout(5000) { result.await() }
                }
                for (orientation in listOf(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE)) {
                    scenario.onActivity { it.requestedOrientation = orientation }
                    Thread.sleep(1500)
                    awaitStatus(scenario, "Offline map")
                    for (layout in listOf("outline", "flowchart", "graph", "pros_cons", "timeline", "tiers", "mind_map")) {
                        js("document.getElementById('layout').value='$layout'; document.getElementById('layout').dispatchEvent(new Event('change'));")
                        val deadline = System.currentTimeMillis() + 20000
                        val ready = if (layout == "flowchart" || layout == "graph") "document.querySelectorAll('#alternate svg g.node').length===3" else "window.ideaMap.viewState().layout==='$layout'"
                        while (js(ready) != "true" && System.currentTimeMillis() < deadline) Thread.sleep(100)
                        assertEquals("Layout $layout orientation $orientation", "true", js(ready))
                        assertEquals("No horizontal overflow: $layout", "true", js("document.documentElement.scrollWidth<=innerWidth"))
                        if (layout != "mind_map") {
                            val selector = if (layout == "flowchart" || layout == "graph") "#alternate svg g.node" else "#alternate button.node-label"
                            js("document.querySelector('$selector').dispatchEvent(new MouseEvent('click',{bubbles:true}));")
                            assertEquals("Details: $layout", "true", js("!document.getElementById('detail').hidden"))
                            js("document.getElementById('hide-details').click()")
                        }
                        scenario.onActivity { activity -> assertTrue("Usable map height", activity.findViewById<WebView>(R.id.map_web).height > 200) }
                        if (layout == "graph" || layout == "tiers") {
                            Thread.sleep(500) // Allow the WebView compositor to present the checked DOM.
                            val screenshot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
                            java.io.File(context.getExternalFilesDir(null), "device-qa-$orientation-$layout.png").outputStream().use { screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                            screenshot.recycle()
                        }
                    }
                }
                js("document.getElementById('layout').value='pros_cons'; document.getElementById('layout').dispatchEvent(new Event('change')); var choice=document.querySelector('[data-node-id=n2] select'); choice.value='pro'; choice.dispatchEvent(new Event('change'));")
                js("document.getElementById('layout').value='tiers'; document.getElementById('layout').dispatchEvent(new Event('change')); document.getElementById('tier-names').value='Plans\\nActions'; document.getElementById('apply-tiers').click(); var choice=document.querySelector('[data-node-id=n3] select'); choice.value='0'; choice.dispatchEvent(new Event('change'));")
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
                assertEquals("true", js("window.ideaMap.viewState().groups.n2==='pro' && window.ideaMap.viewState().assignments.n3===0 && window.ideaMap.viewState().tiers.join(',')==='Plans,Actions'"))
                scenario.onActivity { it.findViewById<Button>(R.id.map_reload).performClick() }
                awaitStatus(scenario,"Offline map")
                assertEquals("true", js("window.ideaMap.viewState().groups.n2==='pro' && window.ideaMap.viewState().assignments.n3===0 && window.ideaMap.viewState().tiers.join(',')==='Plans,Actions'"))
            }
        } finally { app.clearMapViews(id, synthetic = true); db.syntheticTests().delete(id); db.close() }
    }
    @Test fun missingResultStillShowsBackAndNativeError() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        ActivityScenario.launch<MindMapActivity>(Intent(context,MindMapActivity::class.java).putExtra(MindMapActivity.TEST_ID,"missing-"+UUID.randomUUID())).use {
            awaitStatus(it,"MAP_DATA")
        }
    }
}

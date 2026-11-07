package com.hinz.ideamap.render
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
class ViewerSettingsTest {
    @Test fun onlyKnownViewAssignmentsArePersisted() {
        val clean=JSONObject(ViewerSettings.clean("""{"layout":"tiers","tiers":["Problem","Solution"],"groups":{"n":"pro","unknown":"con"},"assignments":{"n":1,"unknown":0},"apiKey":"secret","map":"changed"}""",setOf("n")))
        assertEquals("tiers",clean.getString("layout"));assertFalse(clean.has("apiKey"));assertFalse(clean.has("map"))
        assertFalse(clean.getJSONObject("groups").has("unknown"));assertEquals(1,clean.getJSONObject("assignments").getInt("n"))
    }
    @Test fun malformedAndOversizedPreferencesCannotCrossBoundary() {
        val clean=JSONObject(ViewerSettings.clean("""{"layout":"https://example.org","tiers":[],"groups":{"n":"invented"},"assignments":{"n":99}}""",setOf("n")))
        assertEquals("mind_map",clean.getString("layout"));assertEquals(0,clean.getJSONObject("assignments").length());assertEquals(0,clean.getJSONObject("groups").length())
        try{ViewerSettings.clean("x".repeat(32001),emptySet());fail()}catch(_:IllegalArgumentException){}
    }
}

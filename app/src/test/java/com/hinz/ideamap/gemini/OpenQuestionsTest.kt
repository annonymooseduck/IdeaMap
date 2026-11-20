package com.hinz.ideamap.gemini

import com.hinz.ideamap.redaction.ApprovedNote
import com.hinz.ideamap.render.MapExports
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class OpenQuestionsTest {
    private fun response(vararg questions:String)=JSONObject(validMap()).put("gaps",JSONArray().also { gaps ->
        questions.forEach { gaps.put(JSONObject().put("about_node","n1").put("question",it)) }
    }).toString()
    private val source="The app records and transcribes ideas. We need to decide who waters it. Bring 12 chairs, not 20."
    @Test fun inventedImplementationQuestionsAreOmittedWithoutLosingMap() {
        val result=MapContract.validate(response("Which transcription tool will be used?","How should API formatting instructions work?"),source,true)
        val map=JSONObject(result.formattedJson)
        assertEquals(0,map.getJSONArray("gaps").length());assertEquals(2,map.getJSONArray("nodes").length())
        assertTrue(result.warnings.any{it.startsWith("Omitted 2 open question")})
    }
    @Test fun explicitOpenDecisionKeepsTheSpeakersWordingAndNode() {
        val result=JSONObject(MapContract.validate(response("We need to decide who waters it."),source,true).formattedJson)
        assertEquals("We need to decide who waters it.",result.getJSONArray("gaps").getJSONObject(0).getString("question"))
        assertEquals("n1",result.getJSONArray("gaps").getJSONObject(0).getString("about_node"))
    }
    @Test fun punctuationToleranceDoesNotPermitChangedFactsOrRewordedQuestions() {
        val result=JSONObject(MapContract.validate(response("we need to decide who waters it","Bring 20 chairs, not 12.","Who will water it?"),source,true).formattedJson)
        assertEquals(1,result.getJSONArray("gaps").length())
    }
    @Test fun legacyReadKeepsOrderAndSavedAnswersButMarksUnsupportedQuestionInExport() {
        val raw=response("Which transcription tool will be used?","We need to decide who waters it.")
        val read=MapContract.validate(raw,source)
        assertEquals(JSONObject(raw).toString(),JSONObject(read.formattedJson).toString())
        val export=MapExports.markdown(read.formattedJson,mapOf(0 to ("Owner's existing answer" to true)),source)
        assertTrue(export.contains("Owner's existing answer"));assertTrue(export.contains("[x]"))
        assertEquals(1,Regex("AI suggestion:").findAll(export).count())
    }
    @Test fun missingNodeIsStillRejectedInsteadOfSilentlyOmitted() {
        val raw=JSONObject(response("Invented question?"));raw.getJSONArray("gaps").getJSONObject(0).put("about_node","missing")
        assertThrows(InvalidMap::class.java){MapContract.validate(raw.toString(),source,true)}
    }
    @Test fun bothRequestPathsRequireExplicitVerbatimUnresolvedPassagesAndAllowNone() {
        for(body in listOf(GeminiClient.request("garden-v1"),GeminiClient.noteRequest(ApprovedNote(source)))) {
            val prompt=body.getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text")
            assertTrue(prompt.contains("speaker's own wording"));assertTrue(prompt.contains("gaps: []"))
            assertTrue(prompt.contains("already answered"));assertTrue(prompt.contains("Do not infer missing implementation details"))
        }
    }
}

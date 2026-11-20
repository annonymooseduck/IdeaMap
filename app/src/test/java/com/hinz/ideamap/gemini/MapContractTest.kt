package com.hinz.ideamap.gemini
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import org.json.JSONArray

class MapContractTest {
 private val source = SyntheticFixtures.get("garden-v1").text
 private fun changed(change: (JSONObject)->Unit): String = JSONObject(validMap()).also(change).toString()
 private fun invalid(text: String) { assertThrows(InvalidMap::class.java) { MapContract.validate(text, source) } }
 @Test fun validMapAndExactQuotesPass() { assertTrue(MapContract.validate(validMap(),source).warnings.isEmpty()) }
 @Test fun fourLevelHierarchyIsAccepted() {
   val tree = changed {
     val nodes = it.getJSONArray("nodes")
     val child = nodes.getJSONObject(1)
     nodes.put(JSONObject(child.toString()).put("id", "n3").put("parent_id", child.getString("id")).put("tier", 2))
     nodes.put(JSONObject(child.toString()).put("id", "n4").put("parent_id", "n3").put("tier", 3))
   }
   assertTrue(MapContract.validate(tree, source).warnings.isEmpty())
 }
 @Test fun duplicateIdsRejected() { invalid(changed { it.getJSONArray("nodes").getJSONObject(1).put("id","n1") }) }
 @Test fun missingParentRejected() { invalid(changed { it.getJSONArray("nodes").getJSONObject(1).put("parent_id","missing") }) }
 @Test fun twoRootsRejected() { invalid(changed { it.getJSONArray("nodes").getJSONObject(1).put("parent_id",JSONObject.NULL).put("tier",0) }) }
 @Test fun detachedCycleRejected() { invalid(changed {
   val nodes=it.getJSONArray("nodes"); nodes.getJSONObject(1).put("parent_id","n3")
   nodes.put(JSONObject(nodes.getJSONObject(1).toString()).put("id","n3").put("parent_id","n2").put("tier",2))
 }) }
 @Test fun inconsistentTiersAreDerivedWithoutChangingOtherMapData() {
   val original=JSONObject(changed { it.getJSONArray("nodes").getJSONObject(0).put("tier",7); it.getJSONArray("nodes").getJSONObject(1).put("tier",3) })
   val fixed=MapContract.validate(original.toString(),source)
   val expected=JSONObject(original.toString())
   expected.getJSONArray("nodes").getJSONObject(0).put("tier",0)
   expected.getJSONArray("nodes").getJSONObject(1).put("tier",1)
   assertEquals(expected.toString(),JSONObject(fixed.formattedJson).toString())
   assertTrue(fixed.warnings.any{it.contains("recalculated")})
   assertTrue(MapContract.validate(fixed.formattedJson,source).warnings.isEmpty())
 }
 @Test fun reportedGoalTierIsRecoveredEvenWhenChildrenComeBeforeParents() {
   val map=JSONObject(validMap()); val template=map.getJSONArray("nodes").getJSONObject(1)
   val root=JSONObject(map.getJSONArray("nodes").getJSONObject(0).toString())
   fun child(id:String,parent:String,tier:Int)=JSONObject(template.toString()).put("id",id).put("parent_id",parent).put("tier",tier)
   map.put("nodes",JSONArray().put(child("goal","output",2)).put(child("output","api",2)).put(child("api",root.getString("id"),1)).put(root))
   map.put("cross_links",JSONArray()).put("gaps",JSONArray())
   val result=JSONObject(MapContract.validate(map.toString(),source).formattedJson).getJSONArray("nodes")
   assertEquals(3,result.getJSONObject(0).getInt("tier"))
   assertEquals(2,result.getJSONObject(1).getInt("tier"))
 }
 @Test fun parentlessAndSelfParentTreesRemainRejected() {
   invalid(changed { it.getJSONArray("nodes").getJSONObject(0).put("parent_id","n2") })
   invalid(changed { it.getJSONArray("nodes").getJSONObject(1).put("parent_id","n2") })
 }

 @Test fun brokenCrossLinkRejected() { invalid(changed { it.put("cross_links",JSONArray("""[{"from":"n1","to":"missing","relation":"supports","confidence":"high"}]""")) }) }
 @Test fun brokenGapRejected() { invalid(changed { it.put("gaps",JSONArray("""[{"about_node":"missing","question":"Who?"}]""")) }) }
 @Test fun unmatchedQuoteFlaggedWithoutLosingResult() {
   val result=MapContract.validate(changed { it.getJSONArray("nodes").getJSONObject(1).put("source_quote","Invented statement") },source)
   assertEquals(1,result.warnings.size); assertTrue(result.formattedJson.contains("Invented statement"))
 }
 @Test fun wrongTypesRejected() { invalid(changed { it.getJSONArray("nodes").getJSONObject(0).put("tier","0") }) }
 @Test fun malformedOversizedAndDeepResponsesRejected() {
   invalid("not json"); invalid("{"+" ".repeat(500_001)+"}"); invalid("{".repeat(33)+"}".repeat(33))
 }
 @Test fun unsupportedLayoutRejected() { invalid(changed { it.put("suggested_layout","html") }) }
 @Test fun incompleteOrBlockedApiResultRejected() {
   assertThrows(GeminiFailure::class.java) { GeminiClient.extract(envelope(reason="MAX_TOKENS")) }
   assertThrows(GeminiFailure::class.java) { GeminiClient.extract("""{"promptFeedback":{"blockReason":"SAFETY"}}""") }
 }
 @Test fun ignoresThoughtParts() {
   val body=JSONObject(envelope()); val parts=body.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
   parts.put(JSONObject().put("text","hidden thought").put("thought",true))
   assertEquals(validMap(),GeminiClient.extract(body.toString()))
 }
}

package com.hinz.ideamap.gemini
import org.json.JSONObject
internal fun validMap(): String = """{
 "title":"Garden", "summary":"A fictional garden.",
 "nodes":[
 {"id":"n1","label":"Garden","detail":"","tier":0,"parent_id":null,"tags":[],"source_quote":"fictional community garden"},
 {"id":"n2","label":"Raised beds","detail":"","tier":1,"parent_id":"n1","tags":[],"source_quote":"raised beds"}],
 "cross_links":[], "gaps":[], "suggested_layout":"mind_map"}
 """.trimIndent()
internal fun envelope(text: String = validMap(), reason: String = "STOP") = JSONObject().put("candidates", org.json.JSONArray().put(
 JSONObject().put("finishReason",reason).put("content",JSONObject().put("parts",org.json.JSONArray().put(JSONObject().put("text",text)))))).toString()

package com.hinz.ideamap.gemini

import org.json.JSONArray
import org.json.JSONObject

data class MapValidation(val formattedJson: String, val warnings: List<String>)
class InvalidMap(message: String) : Exception(message)
object MapContract {
    private val layouts = setOf("mind_map", "outline", "flowchart", "pros_cons", "timeline", "graph")
    private fun fail(message: String): Nothing = throw InvalidMap(message)
    fun parseObject(text: String): JSONObject {
        if (text.length > 500_000) fail("Response is too large.")
        var depth = 0; var quoted = false; var escaped = false
        for (c in text) {
            if (quoted) { if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == '"') quoted = false }
            else if (c == '"') quoted = true
            else if (c == '{' || c == '[') { depth++; if (depth > 32) fail("Response is nested too deeply.") }
            else if (c == '}' || c == ']') depth--
        }
        if (quoted || depth != 0 || !text.trim().startsWith("{") || !text.trim().endsWith("}")) fail("Response is not a JSON object.")
        return try {
            val parser = org.json.JSONTokener(text)
            val value = parser.nextValue() as? JSONObject ?: fail("Response is not a JSON object.")
            if (parser.nextClean() != '\u0000') fail("Trailing data after JSON object.")
            value
        } catch (_: Exception) { fail("Response is not valid JSON.") }
    }
    private fun JSONObject.text(key: String, max: Int, empty: Boolean = false): String {
        val value = opt(key) as? String ?: fail("Missing or invalid $key.")
        if ((!empty && value.isBlank()) || value.length > max) fail("Invalid length for $key.")
        return value
    }
    private fun JSONObject.array(key: String, max: Int): JSONArray {
        val value = opt(key) as? JSONArray ?: fail("Missing or invalid $key.")
        if (value.length() > max) fail("Too many $key.")
        return value
    }
    // Ground only fresh responses: cached maps retain gap order so saved answers stay attached.
    fun validate(text: String, source: String, groundQuestions: Boolean = false): MapValidation {
        val root = parseObject(text)
        root.text("title", 200); root.text("summary", 2000)
        if (root.text("suggested_layout", 30) !in layouts) fail("Unknown suggested layout.")
        val nodes = root.array("nodes", 100)
        if (nodes.length() == 0) fail("The map has no nodes.")
        val parents = linkedMapOf<String, String?>(); val tiers = mutableMapOf<String, Int>()
        val warnings = mutableListOf<String>()
        for (i in 0 until nodes.length()) {
            val node = nodes.opt(i) as? JSONObject ?: fail("Invalid node.")
            val id = node.text("id", 80)
            if (id in parents) fail("Duplicate node ID: $id.")
            node.text("label", 160)
            if (node.has("detail")) node.text("detail", 4000, true)
            val tier = node.opt("tier")
            if (tier !is Int || tier !in 0..99) fail("Invalid tier for $id.")
            if (!node.has("parent_id")) fail("Missing parent_id for $id.")
            val parent = if (node.isNull("parent_id")) null else node.text("parent_id", 80)
            parents[id] = parent; tiers[id] = tier
            val quote = node.text("source_quote", 4000)
            if (!SourceQuote.matches(source, quote)) warnings += "Unmatched source quote in $id. Review this node."
            val tags = node.array("tags", 20)
            for (j in 0 until tags.length()) if (tags.opt(j) !is String || tags.getString(j).length > 80) fail("Invalid tag.")
        }
        val roots = parents.filterValues { it == null }.keys
        if (roots.size != 1) fail("Expected exactly one root.")
        val depths = mutableMapOf<String, Int>()
        for ((id, parent) in parents) {
            if (parent != null && parent !in parents) fail("Missing parent for $id.")
            val seen = mutableSetOf<String>(); var cursor: String? = id
            while (cursor != null) {
                if (!seen.add(cursor)) fail("Cycle in parent tree.")
                cursor = parents[cursor]
            }
            depths[id] = seen.size - 1
        }
        val links = root.array("cross_links", 200)
        for (i in 0 until links.length()) {
            val link = links.opt(i) as? JSONObject ?: fail("Invalid cross-link.")
            val from = link.text("from", 80); val to = link.text("to", 80)
            if (from !in parents || to !in parents || from == to) fail("Cross-link refers to an invalid node.")
            link.text("relation", 200)
            if (link.text("confidence", 10) !in setOf("high", "medium", "low")) fail("Invalid cross-link confidence.")
        }
        val gaps = root.array("gaps", 100)
        val grounded = JSONArray()
        for (i in 0 until gaps.length()) {
            val gap = gaps.opt(i) as? JSONObject ?: fail("Invalid gap.")
            if (gap.text("about_node", 80) !in parents) fail("Gap refers to a missing node.")
            val question = gap.text("question", 2000)
            if (!groundQuestions || SourceQuote.matches(source, question)) grounded.put(gap)
        }
        if (groundQuestions && grounded.length() != gaps.length()) {
            root.put("gaps", grounded)
            warnings += "Omitted ${gaps.length() - grounded.length()} open question(s): wording was not found in the selected transcript."
        }
        // Parent relationships are authoritative. Never repair missing parents or cycles.
        if (tiers.any { (id, tier) -> tier != depths.getValue(id) }) {
            for (i in 0 until nodes.length()) {
                val node = nodes.getJSONObject(i)
                node.put("tier", depths.getValue(node.getString("id")))
            }
            warnings += "Hierarchy levels recalculated from parent relationships."
        }
        return MapValidation(root.toString(2), warnings)
    }
    fun schema(): JSONObject {
        fun str() = JSONObject().put("type", "string")
        fun arr(item: JSONObject) = JSONObject().put("type", "array").put("items", item)
        fun obj(fields: Map<String, JSONObject>) = JSONObject().put("type", "object")
            .put("properties", JSONObject(fields)).put("required", JSONArray(fields.keys.toList())).put("additionalProperties", false)
        val node = obj(linkedMapOf("id" to str(), "label" to str(), "detail" to str(),
            "tier" to JSONObject().put("type", "integer"), "parent_id" to JSONObject().put("type", JSONArray(listOf("string", "null"))),
            "tags" to arr(str()), "source_quote" to str()))
        val link = obj(linkedMapOf("from" to str(), "to" to str(), "relation" to str(), "confidence" to str().put("enum", JSONArray(listOf("high","medium","low")))))
        return obj(linkedMapOf("title" to str(), "summary" to str(), "nodes" to arr(node), "cross_links" to arr(link),
            "gaps" to arr(obj(linkedMapOf("about_node" to str(), "question" to str()))), "suggested_layout" to str().put("enum", JSONArray(layouts.toList()))))
    }
}

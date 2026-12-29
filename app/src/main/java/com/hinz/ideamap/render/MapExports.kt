package com.hinz.ideamap.render

import org.json.JSONObject

/** Text is escaped; model IDs are never executable Mermaid identifiers. */
object MapExports {
    private fun md(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace(Regex("([\\\\`*_{}\\[\\]()#+.!|>-])"), "\\\\$1").replace("\n", " ").replace("\r", " ")
    private fun mermaidLabel(s: String) = buildString {
        s.forEach { c -> if (c.isLetterOrDigit() || c == ' ') append(c) else append("#${c.code};") }
    }
    fun markdown(
        json: String,
        answers: Map<Int, Pair<String, Boolean>> = emptyMap(),
        transcript: String? = null,
        groundedMergeQuestions: Set<Int> = emptySet(),
        headingLevel: Int = 1,
    ): String {
        require(headingLevel in 1..5)
        val heading = "#".repeat(headingLevel)
        val map = JSONObject(json); val nodes = map.getJSONArray("nodes"); val gaps = map.getJSONArray("gaps")
        return buildString {
            append("$heading ${md(map.getString("title"))}\n\n${md(map.getString("summary"))}\n\n")
            fun visit(parent: String?, depth: Int) {
                require(depth < 500)
                for (i in 0 until nodes.length()) {
                    val n = nodes.getJSONObject(i)
                    val p = if (n.isNull("parent_id")) null else n.getString("parent_id")
                    if (p != parent) continue
                    val indent = "  ".repeat(depth)
                    append("$indent- **${md(n.getString("label"))}**: ${md(n.optString("detail"))}\n")
                    append("$indent  Source: ${md(n.getString("source_quote"))}\n")
                    visit(n.getString("id"), depth + 1)
                }
            }
            visit(null, 0)
            val links = map.getJSONArray("cross_links")
            val labels = (0 until nodes.length()).associate { nodes.getJSONObject(it).let { n -> n.getString("id") to n.getString("label") } }
            if (links.length() > 0) append("\n${heading}# Connections\n\n")
            for (i in 0 until links.length()) {
                val link = links.getJSONObject(i)
                append("- ${md(labels[link.getString("from")].orEmpty())} → ${md(labels[link.getString("to")].orEmpty())}: ${md(link.getString("relation"))} (${md(link.getString("confidence"))})\n")
            }
            if (gaps.length() > 0) append("\n${heading}# Open questions\n\n")
            for (i in 0 until gaps.length()) {
                val answer = answers[i]
                append("- [${if (answer?.second == true) "x" else " "}] ${md(gaps.getJSONObject(i).getString("question"))}\n")
                if (i !in groundedMergeQuestions && !com.hinz.ideamap.gemini.SourceQuote.matches(transcript.orEmpty(), gaps.getJSONObject(i).getString("question")))
                    append("  AI suggestion: review against your original note.\n")
                if (!answer?.first.isNullOrBlank()) append("  Local answer: ${md(answer!!.first)}\n")
            }
        }
    }
    fun mermaid(json: String): String {
        val map = JSONObject(json); val nodes = map.getJSONArray("nodes")
        val ids = (0 until nodes.length()).associate { nodes.getJSONObject(it).getString("id") to "n$it" }
        return buildString {
            append("flowchart TB\n")
            for (i in 0 until nodes.length()) {
                val n = nodes.getJSONObject(i)
                append("  n$i[\"${mermaidLabel(n.getString("label"))}\"]\n")
                if (!n.isNull("parent_id")) append("  ${ids.getValue(n.getString("parent_id"))} --> n$i\n")
            }
            val links = map.getJSONArray("cross_links")
            for (i in 0 until links.length()) {
                val link = links.getJSONObject(i)
                append("  ${ids.getValue(link.getString("from"))} -. \"${mermaidLabel(link.getString("relation"))}\" .-> ${ids.getValue(link.getString("to"))}\n")
            }
        }
    }
}

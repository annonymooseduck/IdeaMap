package com.hinz.ideamap.merge

import com.hinz.ideamap.gemini.MapContract
import com.hinz.ideamap.gemini.SourceQuote
import com.hinz.ideamap.redaction.EntityMention
import com.hinz.ideamap.redaction.RedactionRules
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class MergeEvidence(val recordingId: String, val quote: String)
internal data class MergeMap(
    val json: String,
    val evidence: Map<String, List<MergeEvidence>> = emptyMap(),
    val resolutions: Map<Int, MergeEvidence> = emptyMap(),
    val privatePhrases: Set<String> = emptySet(),
)
internal enum class ChangeKind(val wire: String, val label: String) {
    ADD("add", "Add branch"), SUPPORT("support", "Add source"),
    UPDATE("update", "Add to branch detail"), QUESTION("question", "Add open question"),
    RESOLVE("resolve", "Resolve question"), CONFLICT("conflict", "Flag possible conflict"),
}
internal data class MergeChange(
    val kind: ChangeKind,
    val target: String,
    val label: String,
    val detail: String,
    val quote: String,
)
internal data class MergePayload(val context: String, val note: String, val mapping: Map<String, String>) {
    fun hide(phrase: String): MergePayload {
        require(phrase.isNotBlank() && phrase.length <= 500)
        val mentions = listOf(EntityMention(phrase, "PRIVATE"))
        val updated = redact(mentions, includeNote = true)
        require(updated.context != context || updated.note != note) { "Choose a phrase visible in the preview." }
        return updated
    }

    fun redact(mentions: List<EntityMention>, includeNote: Boolean = false): MergePayload {
        val json = JSONObject(context)
        val reserved = (RedactionRules.token.findAll(context) + RedactionRules.token.findAll(note))
            .associate { it.value to (mapping[it.value] ?: it.value) }
        var localKey = reserved
        fun redact(value: String): String {
            val result = RedactionRules.redact(value, mentions, localKey)
            localKey = result.mapping
            return result.text
        }
        for (branch in json.getJSONArray("branches").objects()) {
            branch.put("label", redact(branch.getString("label")))
            branch.put("detail", redact(branch.getString("detail")))
        }
        for (question in json.getJSONArray("open_questions").objects()) {
            question.put("question", redact(question.getString("question")))
        }
        val updatedNote = if (includeNote) redact(note) else note
        val updatedContext = json.toString(2)
        require(updatedContext.length <= 30_000 && updatedNote.length <= 30_000) { "This preview is too large." }
        return MergePayload(updatedContext, updatedNote, localKey.filter { (k, v) -> k != v })
    }
}

internal object MapMerge {
    fun context(map: MergeMap, closedQuestions: Set<Int> = emptySet()): String {
        val json = JSONObject(map.json)
        val nodes = json.getJSONArray("nodes").objects()
        val nodesById = nodes.mapIndexed { index, node -> node.getString("id") to "N" + (index + 1) }.toMap()
        val context = JSONObject().put("branches", JSONArray(nodes.mapIndexed { index, node ->
            JSONObject().put("ref", "N" + (index + 1))
                .put("parent", nodesById[node.optString("parent_id")] ?: JSONObject.NULL)
                .put("label", node.getString("label")).put("detail", node.optString("detail"))
        }))
        val questions = json.getJSONArray("gaps").objects().mapIndexedNotNull { index, gap ->
            if (index in map.resolutions || index in closedQuestions) null else JSONObject().put("ref", "Q" + (index + 1))
                .put("branch", nodesById.getValue(gap.getString("about_node")))
                .put("question", gap.getString("question"))
        }
        return context.put("open_questions", JSONArray(questions)).toString(2)
    }

    fun payload(
        map: MergeMap, note: String, noteMapping: Map<String, String>, closedQuestions: Set<Int> = emptySet(),
    ): MergePayload {
        val context = context(map, closedQuestions)
        require(context.length <= 20_000 && note.length <= 20_000) { "This map or transcript is too large for a merge preview." }
        val known = (map.privatePhrases + noteMapping.values).filter {
            it.isNotBlank() && it.length <= 500 && !RedactionRules.token.containsMatchIn(it)
        }.map { EntityMention(it, "PRIVATE") }
        return MergePayload(context, note, noteMapping).redact(known)
    }

    fun schema(): JSONObject {
        val fields = JSONObject().put("kind", JSONObject().put("type", "string")
            .put("enum", JSONArray(ChangeKind.entries.map { it.wire })))
        val names = listOf("kind", "target", "label", "detail", "quote")
        names.drop(1).forEach { fields.put(it, JSONObject().put("type", "string")) }
        fun obj(properties: JSONObject, required: List<String>) = JSONObject().put("type", "object")
            .put("properties", properties).put("required", JSONArray(required)).put("additionalProperties", false)
        return obj(JSONObject().put("changes", JSONObject().put("type", "array")
            .put("items", obj(fields, names))), listOf("changes"))
    }

    fun parse(raw: String, payload: MergePayload, map: MergeMap, selectedTranscript: String): List<MergeChange> {
        val saved = JSONObject(map.json)
        val nodes = saved.getJSONArray("nodes").objects()
        val gaps = saved.getJSONArray("gaps").objects()
        val offeredQuestions = JSONObject(payload.context).getJSONArray("open_questions").objects()
            .map { it.getString("ref") }.toSet()
        val changes = MapContract.parseObject(raw).getJSONArray("changes")
        require(changes.length() <= 30) { "Google proposed too many changes." }
        val known = (RedactionRules.token.findAll(payload.context) + RedactionRules.token.findAll(payload.note))
            .map { it.value }.toSet()
        fun read(change: JSONObject, key: String, limit: Int): String {
            val value = (change.opt(key) as? String)?.trim() ?: error("Google returned an invalid merge field.")
            require(value.length <= limit && RedactionRules.token.findAll(value).all { it.value in known }) {
                "Google returned an invalid field or changed a privacy placeholder."
            }
            return value
        }
        return changes.objects().map { change ->
            val kind = ChangeKind.entries.find { it.wire == change.optString("kind") }
                ?: error("Google proposed an unknown change.")
            val ref = read(change, "target", 8)
            val target = if (kind == ChangeKind.RESOLVE) {
                val index = reference(ref, "Q")
                require(index in gaps.indices && ref in offeredQuestions) { "Google referenced an unavailable open question." }
                index.toString()
            } else {
                val index = reference(ref, "N")
                require(index in nodes.indices) { "Google referenced an unknown map branch." }
                nodes[index].getString("id")
            }
            val quote = read(change, "quote", 500)
            val restored = RedactionRules.restore(quote, payload.mapping)
            require(matchesWords(payload.note, quote) && matchesWords(selectedTranscript, restored)) {
                "A proposed change could not be verified against this recording's transcript."
            }
            val label = RedactionRules.restore(read(change, "label", 160), payload.mapping)
            val detail = RedactionRules.restore(read(change, "detail", 1000), payload.mapping)
            if (kind == ChangeKind.ADD) require(label.isNotBlank() && label.length <= 160) { "Google returned an invalid label." }
            if (kind == ChangeKind.UPDATE || kind == ChangeKind.CONFLICT)
                require(detail.isNotBlank() && detail.length <= 1000) { "Google returned an invalid detail." }
            MergeChange(kind, target, label, detail, restored)
        }.distinct()
    }

    private fun matchesWords(source: String, quote: String): Boolean {
        val input = SourceQuote.words(source)
        val excerpt = SourceQuote.words(quote)
        return excerpt.isNotEmpty() && (0..input.size - excerpt.size).any { start ->
            excerpt.indices.all { offset -> input[start + offset] == excerpt[offset] }
        }
    }

    private fun reference(value: String, prefix: String): Int =
        value.takeIf { it.matches(Regex("$prefix[1-9][0-9]{0,2}")) }?.drop(1)?.toInt()?.minus(1) ?: -1

    fun apply(map: MergeMap, sourceId: String, changes: List<MergeChange>, privatePhrases: Set<String>): MergeMap {
        require(changes.isNotEmpty()) { "Choose a change to apply." }
        val json = JSONObject(map.json)
        val nodes = json.getJSONArray("nodes")
        val gaps = json.getJSONArray("gaps")
        val byId = nodes.objects().associateBy { it.getString("id") }
        val resolutions = map.resolutions.toMutableMap()
        val evidence = map.evidence.toMutableMap()
        fun record(nodeId: String, quote: String) {
            evidence[nodeId] = (evidence[nodeId].orEmpty() + MergeEvidence(sourceId, quote)).distinct()
        }
        for ((kind, target, label, detail, quote) in changes) {
            when (kind) {
                ChangeKind.ADD, ChangeKind.CONFLICT -> {
                    val parent = byId.getValue(target)
                    require(nodes.length() < 100) { "This map has reached its 100-branch limit." }
                    val id = "merge-" + UUID.randomUUID()
                    nodes.put(JSONObject().put("id", id).put("label", if (kind == ChangeKind.ADD) label else "Possible conflict")
                        .put("detail", detail).put("tier", parent.getInt("tier") + 1).put("parent_id", target)
                        .put("source_quote", quote).put("tags", JSONArray()))
                    record(id, quote)
                }
                ChangeKind.UPDATE -> {
                    val node = byId.getValue(target)
                    val previous = node.optString("detail")
                    val combined = if (previous.isBlank() || previous == detail) detail else "$previous\n\n$detail"
                    require(combined.length <= 4000) { "This branch's detail is too long. Apply fewer changes." }
                    node.put("detail", combined)
                    record(target, quote)
                }
                ChangeKind.SUPPORT -> {
                    byId.getValue(target)
                    record(target, quote)
                }
                ChangeKind.QUESTION -> {
                    require(gaps.length() < 100) { "This map has reached its 100-question limit." }
                    if (gaps.objects().none { it.getString("about_node") == target && SourceQuote.words(it.getString("question")) == SourceQuote.words(quote) })
                        gaps.put(JSONObject().put("about_node", target).put("question", quote))
                }
                ChangeKind.RESOLVE -> resolutions[target.toInt()] = MergeEvidence(sourceId, quote)
            }
        }
        return MergeMap(json.toString(), evidence, resolutions, map.privatePhrases + privatePhrases)
    }
}

internal fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }

package com.hinz.ideamap.render

import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.merge.MergeEvidence
import com.hinz.ideamap.merge.MergeTarget
import com.hinz.ideamap.merge.displayName
import com.hinz.ideamap.merge.objects
import com.hinz.ideamap.ui.RecordingExportContent
import com.hinz.ideamap.ui.RecordingExportFormat
import org.json.JSONObject

internal data class RecordingExportDocument(val name: String, val text: String)

internal class RecordingExportUnavailable(message: String) : IllegalStateException(message)

/** Read only persisted recording data and the same local question state used by the map viewer. */
internal suspend fun prepareRecordingExport(
    app: IdeaMapApp,
    sessionId: String,
    content: RecordingExportContent,
    format: RecordingExportFormat,
): RecordingExportDocument {
    require(content == RecordingExportContent.MAP || format == RecordingExportFormat.OBSIDIAN)
    app.ready.await()
    val recording = app.repository.get(sessionId) ?: throw RecordingExportUnavailable("This recording is unavailable.")
    val title = recording.displayName()
    val transcript = if (content != RecordingExportContent.MAP) {
        TranscriptMarkdown.selected(recording, app.cleanup.get(sessionId))
            ?: throw RecordingExportUnavailable("Save a reviewed transcript before exporting.")
    } else null
    val map = if (content != RecordingExportContent.TRANSCRIPT) app.merges.target(sessionId) else null
    val preferences = if (map != null && (format == RecordingExportFormat.OBSIDIAN || format == RecordingExportFormat.MARKDOWN)) {
        app.getSharedPreferences("map-views", 0).all
    } else emptyMap()

    return when (content) {
        RecordingExportContent.MAP -> savedMapDocument(checkNotNull(map), preferences, format)
        RecordingExportContent.TRANSCRIPT -> RecordingExportDocument(
            obsidianNoteName("$title - Transcript"),
            "# ${transcriptMarkdownLabel(title)}\n\n" + transcriptMarkdownBody(recording, checkNotNull(transcript)),
        )
        RecordingExportContent.BOTH -> RecordingExportDocument(
            obsidianNoteName(title),
            combinedRecordingMarkdown(title, checkNotNull(map), preferences, transcriptMarkdownBody(recording, checkNotNull(transcript))),
        )
    }
}

internal fun combinedRecordingMarkdown(
    title: String,
    map: MergeTarget,
    preferences: Map<String, *>,
    transcriptBody: String,
): String = buildString {
    append("# ${transcriptMarkdownLabel(title)}\n\n")
    append("## Map\n\n")
    append(savedMapMarkdown(map, preferences, headingLevel = 3).trimEnd())
    append("\n\n## Reviewed transcript\n\n")
    append(transcriptBody)
}

private fun savedMapDocument(
    target: MergeTarget,
    preferences: Map<String, *>,
    format: RecordingExportFormat,
): RecordingExportDocument {
    val json = target.map.json
    val name = if (format == RecordingExportFormat.OBSIDIAN) obsidianNoteName(JSONObject(json).getString("title"))
        else "IdeaMap.${format.suffix}"
    val text = when (format) {
        RecordingExportFormat.JSON -> json
        RecordingExportFormat.MARKDOWN, RecordingExportFormat.OBSIDIAN -> savedMapMarkdown(target, preferences)
        RecordingExportFormat.MERMAID -> MapExports.mermaid(json)
    }
    return RecordingExportDocument(name, text)
}

private fun savedMapMarkdown(target: MergeTarget, preferences: Map<String, *>, headingLevel: Int = 1): String {
    val json = target.map.json
    val baseCount = JSONObject(target.baseJson).getJSONArray("gaps").length()
    val mergedQuestions = (baseCount until JSONObject(json).getJSONArray("gaps").length()).toSet()
    val key = "session:${target.id}:${mapFingerprint(target.baseJson)}"
    val answers = mapExportAnswers(json, preferences, key, target.map.resolutions, mergedQuestions)
    return MapExports.markdown(json, answers, target.baseTranscript, mergedQuestions, headingLevel)
}

internal fun mapExportAnswers(
    json: String,
    preferences: Map<String, *>,
    key: String,
    resolutions: Map<Int, MergeEvidence>,
    groundedMergeQuestions: Set<Int>,
): Map<Int, Pair<String, Boolean>> {
    val gaps = JSONObject(json).getJSONArray("gaps").objects()
    return gaps.mapIndexed { index, gap ->
        val questionId = mapQuestionId(index, gap, isMerged = index in groundedMergeQuestions)
        val saved = (preferences["$key:answer:$questionId"] as? String).orEmpty()
        val resolution = resolutions[index]
        val resolved = resolution != null || preferences["$key:resolved:$questionId"] == true
        index to (saved.ifBlank { resolution?.quote.orEmpty() } to resolved)
    }.toMap()
}

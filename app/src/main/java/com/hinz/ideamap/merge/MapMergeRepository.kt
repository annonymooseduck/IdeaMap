package com.hinz.ideamap.merge

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.withTransaction
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.data.IdeaMapDatabase
import com.hinz.ideamap.gemini.GeminiClient
import com.hinz.ideamap.gemini.MapContract
import com.hinz.ideamap.queue.MapQueue
import com.hinz.ideamap.redaction.RedactionDraft
import com.hinz.ideamap.redaction.RedactionRules
import com.hinz.ideamap.redaction.SelectedTranscript
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

@Entity(
    tableName = "map_merges",
    foreignKeys = [ForeignKey(
        entity = RedactionDraft::class, parentColumns = ["sessionId"], childColumns = ["sessionId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index(value = ["sessionId", "baseRevision", "sourceId"], unique = true)],
)
data class MapMergeRevision(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: String,
    val baseRevision: String,
    val sourceId: String,
    val mapJson: String,
    val evidenceJson: String,
    val resolutionsJson: String,
    val privatePhrasesJson: String,
)

@Dao
interface MapMergeDao {
    @Query("SELECT * FROM map_merges WHERE sessionId = :id AND baseRevision = :base ORDER BY id DESC LIMIT 1")
    suspend fun latest(id: String, base: String): MapMergeRevision?

    @Query("SELECT sourceId FROM map_merges WHERE sessionId = :id AND baseRevision = :base")
    suspend fun sources(id: String, base: String): List<String>

    @Insert suspend fun insert(row: MapMergeRevision): Long
    @Query("DELETE FROM map_merges WHERE id = :id") suspend fun undo(id: Long): Int
    @Query("DELETE FROM map_merges WHERE sessionId = :id") suspend fun deleteMap(id: String)
}

internal data class MergeTarget(
    val id: String,
    val baseRevision: String,
    val latest: Long?,
    val sourceIds: List<String>,
    val baseJson: String,
    val baseTranscript: String,
    val map: MergeMap,
)

internal data class MergeReview(
    val target: MergeTarget,
    val sourceId: String,
    val scanRevision: String,
    val transcript: String,
    val payload: MergePayload,
    val model: String,
)

internal class MapMergeRepository(private val app: IdeaMapApp, private val database: IdeaMapDatabase) {
    private val dao = database.merges()
    private val client = GeminiClient()

    suspend fun target(id: String): MergeTarget = database.withTransaction { readTarget(id) }

    private suspend fun readTarget(id: String): MergeTarget {
        val draft = checkNotNull(app.redactions.dao.get(id)?.takeIf { it.state == "SUCCEEDED" }) { "This map is no longer available." }
        val valid = MapContract.validate(checkNotNull(draft.resultJson), draft.preview)
        val mapping = RedactionRules.mapping(draft.mappingJson)
        val baseJson = RedactionRules.restoreMap(valid.formattedJson, mapping)
        val source = RedactionRules.restore(draft.preview, mapping)
        val latest = dao.latest(id, draft.revision)
        val map = latest?.toMap() ?: MergeMap(baseJson, privatePhrases = mapping.values.toSet())
        return MergeTarget(id, draft.revision, latest?.id, dao.sources(id, draft.revision), baseJson, source, map)
    }

    suspend fun readyScan(sourceId: String): RedactionDraft? {
        val session = app.repository.get(sourceId) ?: return null
        val selected = runCatching { SelectedTranscript.text(session.rawTranscript, app.cleanup.get(sourceId)) }.getOrNull()
        return app.redactions.dao.get(sourceId)?.takeIf { it.source == selected && it.state in listOf("PREVIEW", "SUCCEEDED") }
    }

    suspend fun prepare(target: MergeTarget, sourceId: String): MergeReview = database.withTransaction {
        require(sourceId != target.id && sourceId !in target.sourceIds) { "This recording is already part of the map." }
        checkTarget(target)
        val draft = checkNotNull(readyScan(sourceId)) { "Prepare a privacy preview for this recording first." }
        val baseCount = JSONObject(target.baseJson).getJSONArray("gaps").length()
        val preferences = app.getSharedPreferences("map-views", 0)
        val key = "session:" + target.id + ":" + com.hinz.ideamap.render.mapFingerprint(target.baseJson)
        val closed = JSONObject(target.map.json).getJSONArray("gaps").objects().mapIndexedNotNull { index, gap ->
            val suffix = com.hinz.ideamap.render.mapQuestionId(index, gap, isMerged = index >= baseCount)
            index.takeIf { preferences.getBoolean("$key:resolved:$suffix", false) }
        }.toSet()
        val payload = MapMerge.payload(target.map, draft.preview, RedactionRules.mapping(draft.mappingJson), closed)
        MergeReview(target, sourceId, draft.revision, draft.source, payload, app.geminiSettings.model())
    }

    suspend fun propose(review: MergeReview): List<MergeChange> = MapQueue.lock.withLock {
        database.withTransaction { checkReview(review) }
        val key = checkNotNull(app.geminiSettings.key()?.takeIf { it.isNotBlank() }) { "Save your Gemini API key in settings first." }
        val manager = app.getSystemService(android.net.ConnectivityManager::class.java)
        check(manager.getNetworkCapabilities(manager.activeNetwork)?.hasCapability(
            android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED,
        ) == true) { "Connect to the internet, then approve the preview again." }
        val queue = MapQueue(app)
        check(queue.used() < queue.limit()) { "Your daily map limit has been reached." }
        val now = System.currentTimeMillis()
        check(now - queue.prefs.getLong("last", 0) >= 60_000) { "Wait at least one minute between Gemini map requests." }
        check(queue.prefs.edit().putString("day", java.time.LocalDate.now().toString())
            .putInt("used", queue.used() + 1).putLong("last", now).commit()) { "Could not save the request count." }
        val raw = try {
            client.generateMerge(review.payload, review.model, key)
        } catch (e: java.io.IOException) {
            throw IllegalStateException("The merge request failed. Delivery is uncertain. Review before trying again.", e)
        }
        MapMerge.parse(raw, review.payload, review.target.map, review.transcript)
    }

    suspend fun apply(review: MergeReview, changes: List<MergeChange>) = database.withTransaction {
        checkReview(review)
        val updated = MapMerge.apply(review.target.map, review.sourceId, changes, review.payload.mapping.values.toSet())
        check(dao.insert(updated.toRevision(review.target, review.sourceId)) > 0) { "Could not save the merge." }
    }

    suspend fun undo(target: MergeTarget) = database.withTransaction {
        checkTarget(target)
        val latest = checkNotNull(target.latest) { "There is no merge to undo." }
        check(dao.undo(latest) == 1) { "Could not undo this merge." }
    }

    suspend fun deleteBase(id: String, revision: String) = database.withTransaction {
        app.redactions.deleteMap(id, revision)
        dao.deleteMap(id)
    }

    private suspend fun checkTarget(target: MergeTarget) {
        val row = app.redactions.dao.get(target.id)
        check(row?.state == "SUCCEEDED" && row.revision == target.baseRevision &&
            dao.latest(target.id, target.baseRevision)?.id == target.latest) { "This map changed. Reopen it before merging." }
    }

    private suspend fun checkReview(review: MergeReview) {
        checkTarget(review.target)
        val current = readyScan(review.sourceId)
        check(current?.revision == review.scanRevision && current.source == review.transcript) {
            "This recording or its privacy preview changed. Prepare the merge again."
        }
    }
}

private fun MergeMap.toRevision(target: MergeTarget, sourceId: String): MapMergeRevision {
    fun MergeEvidence.toJson() = JSONObject().put("recording", recordingId).put("quote", quote)
    val citations = JSONObject()
    evidence.forEach { (node, values) -> citations.put(node, JSONArray(values.map { it.toJson() })) }
    val answers = JSONObject()
    resolutions.forEach { (index, value) -> answers.put(index.toString(), value.toJson()) }
    return MapMergeRevision(sessionId = target.id, baseRevision = target.baseRevision, sourceId = sourceId,
        mapJson = json, evidenceJson = citations.toString(), resolutionsJson = answers.toString(),
        privatePhrasesJson = JSONArray(privatePhrases.toList()).toString())
}

private fun MapMergeRevision.toMap(): MergeMap {
    fun JSONObject.toEvidence() = MergeEvidence(getString("recording"), getString("quote"))
    val evidence = JSONObject(evidenceJson)
    val resolutions = JSONObject(resolutionsJson)
    val phrases = JSONArray(privatePhrasesJson)
    return MergeMap(mapJson,
        evidence.keys().asSequence().associateWith { evidence.getJSONArray(it).objects().map { value -> value.toEvidence() } },
        resolutions.keys().asSequence().associate { it.toInt() to resolutions.getJSONObject(it).toEvidence() },
        (0 until phrases.length()).map { phrases.getString(it) }.toSet(),
    )
}

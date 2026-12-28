package com.hinz.ideamap.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.withTransaction
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "recording_folders", indices = [Index(value = ["nameKey"], unique = true)])
data class RecordingFolder(@PrimaryKey val id: String, val name: String, val nameKey: String)

@Entity(
    tableName = "recording_folder_memberships",
    foreignKeys = [
        ForeignKey(entity = Session::class, parentColumns = ["id"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = RecordingFolder::class, parentColumns = ["id"], childColumns = ["folderId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("folderId")],
)
data class RecordingFolderMembership(@PrimaryKey val sessionId: String, val folderId: String)

@Dao
interface RecordingFolderDao {
    @Query("SELECT * FROM recording_folders ORDER BY nameKey")
    fun observeFolders(): Flow<List<RecordingFolder>>

    @Query("SELECT * FROM recording_folder_memberships")
    fun observeMemberships(): Flow<List<RecordingFolderMembership>>

    @Query("SELECT EXISTS(SELECT 1 FROM recording_folders WHERE id = :id)")
    suspend fun exists(id: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM sessions WHERE id = :id AND status != 'RECORDING')")
    suspend fun canFile(id: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(folder: RecordingFolder): Long

    @Query("UPDATE OR IGNORE recording_folders SET name = :name, nameKey = :nameKey WHERE id = :id")
    suspend fun rename(id: String, name: String, nameKey: String): Int

    @Query("DELETE FROM recording_folders WHERE id = :id")
    suspend fun delete(id: String): Int

    @Query("DELETE FROM recording_folder_memberships WHERE sessionId = :id")
    suspend fun unfile(id: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun file(membership: RecordingFolderMembership)
}

class RecordingFolders(private val database: IdeaMapDatabase) {
    private val dao = database.folders()
    val folders = dao.observeFolders()
    val memberships = dao.observeMemberships()

    suspend fun create(name: String) {
        val clean = cleanName(name)
        check(dao.insert(RecordingFolder(UUID.randomUUID().toString(), clean, clean.lowercase(Locale.ROOT))) != -1L) {
            "A folder with that name already exists."
        }
    }

    suspend fun rename(id: String, name: String) = database.withTransaction {
        check(dao.exists(id)) { "This folder is no longer available." }
        val clean = cleanName(name)
        check(dao.rename(id, clean, clean.lowercase(Locale.ROOT)) == 1) {
            "A folder with that name already exists."
        }
    }

    suspend fun delete(id: String) {
        check(dao.delete(id) == 1) { "This folder is no longer available." }
    }

    suspend fun move(ids: List<String>, folderId: String?) = database.withTransaction {
        check(folderId == null || dao.exists(folderId)) { "The destination folder is no longer available." }
        for (id in ids.distinct()) {
            check(dao.canFile(id)) { "A selected recording changed. Reopen the selection and try again." }
            if (folderId == null) dao.unfile(id)
            else dao.file(RecordingFolderMembership(id, folderId))
        }
    }

    private fun cleanName(name: String): String {
        val clean = name.trim()
        require(clean.isNotEmpty() && clean.length <= 80 && clean.none { it.isISOControl() }) {
            "Enter a folder name of up to 80 characters."
        }
        return clean
    }
}

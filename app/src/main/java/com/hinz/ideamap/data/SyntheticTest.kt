package com.hinz.ideamap.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "synthetic_tests")
data class SyntheticTest(
    @PrimaryKey val id: String,
    val fixtureId: String,
    val inputText: String,
    val model: String,
    val createdAt: Long,
    val status: String = "READY",
    val resultJson: String? = null,
    val warnings: String? = null,
    val error: String? = null,
)
@Dao interface SyntheticTestDao {
    @Query("SELECT * FROM synthetic_tests ORDER BY createdAt DESC") fun observe(): Flow<List<SyntheticTest>>
    @Query("SELECT * FROM synthetic_tests WHERE id = :id") suspend fun get(id: String): SyntheticTest?
    @Insert suspend fun insert(test: SyntheticTest)
    @Query("UPDATE synthetic_tests SET status = 'SENDING', error = NULL WHERE id = :id AND status = 'READY'") suspend fun claim(id: String): Int
    @Query("UPDATE synthetic_tests SET status = :status, resultJson = :json, warnings = :warnings, error = :error WHERE id = :id AND status = 'SENDING'")
    suspend fun finish(id: String, status: String, json: String?, warnings: String?, error: String?): Int
    @Query("UPDATE synthetic_tests SET status = 'INTERRUPTED', error = 'The previous send was interrupted. Google may have received it. It will not be sent again automatically.' WHERE status = 'SENDING'") suspend fun recover(): Int
    @Query("DELETE FROM synthetic_tests WHERE id = :id AND status != 'SENDING'") suspend fun delete(id: String): Int
}

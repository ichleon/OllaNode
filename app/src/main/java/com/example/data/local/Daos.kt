package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface LocalModelDao {
    @Query("SELECT * FROM local_models ORDER BY isLoaded DESC, importedAt DESC")
    fun observeAll(): Flow<List<LocalModelEntity>>

    @Query("SELECT * FROM local_models ORDER BY isLoaded DESC, importedAt DESC")
    suspend fun getAll(): List<LocalModelEntity>

    @Query("SELECT * FROM local_models WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): LocalModelEntity?

    @Query("SELECT * FROM local_models WHERE name = :name LIMIT 1")
    suspend fun getByName(name: String): LocalModelEntity?

    @Query("SELECT * FROM local_models WHERE isLoaded = 1 LIMIT 1")
    suspend fun getLoaded(): LocalModelEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(model: LocalModelEntity): Long

    @Update
    suspend fun update(model: LocalModelEntity)

    @Query("UPDATE local_models SET isLoaded = 0")
    suspend fun clearLoadedFlags()

    @Query("UPDATE local_models SET isLoaded = CASE WHEN id = :id THEN 1 ELSE 0 END")
    suspend fun setLoadedModel(id: Long)

    @Query("DELETE FROM local_models WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface TerminalDao {
    @Query("SELECT * FROM terminal_entries WHERE sessionId = :sessionId ORDER BY timestamp ASC, id ASC")
    fun observeSession(sessionId: String = "default"): Flow<List<TerminalEntryEntity>>

    @Query("SELECT * FROM terminal_entries WHERE sessionId = :sessionId ORDER BY timestamp ASC, id ASC")
    suspend fun getSession(sessionId: String = "default"): List<TerminalEntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: TerminalEntryEntity): Long

    @Update
    suspend fun update(entry: TerminalEntryEntity)

    @Query("DELETE FROM terminal_entries WHERE sessionId = :sessionId")
    suspend fun clearSession(sessionId: String = "default")

    @Query("DELETE FROM terminal_entries WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface PromptSnippetDao {
    @Query("SELECT * FROM prompt_snippets ORDER BY createdAt DESC, id DESC")
    fun observeAll(): Flow<List<PromptSnippetEntity>>

    @Query("SELECT COUNT(*) FROM prompt_snippets")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(snippet: PromptSnippetEntity): Long

    @Update
    suspend fun update(snippet: PromptSnippetEntity)

    @Delete
    suspend fun delete(snippet: PromptSnippetEntity)

    @Query("DELETE FROM prompt_snippets WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface RequestLogDao {
    @Query("SELECT * FROM request_logs ORDER BY timestamp DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int = 300): Flow<List<RequestLogEntity>>

    @Query("SELECT * FROM request_logs ORDER BY timestamp DESC, id DESC LIMIT :limit")
    suspend fun getRecent(limit: Int = 200): List<RequestLogEntity>

    @Insert
    suspend fun insert(log: RequestLogEntity): Long

    @Query("DELETE FROM request_logs WHERE id NOT IN (SELECT id FROM request_logs ORDER BY timestamp DESC, id DESC LIMIT :keep)")
    suspend fun trim(keep: Int = 500)

    @Query("DELETE FROM request_logs")
    suspend fun clearAll()
}

@Dao
interface ArtifactDao {
    @Query("SELECT * FROM artifacts ORDER BY updatedAt DESC, id DESC")
    fun observeAll(): Flow<List<ArtifactEntity>>

    @Query("SELECT * FROM artifacts ORDER BY updatedAt DESC, id DESC")
    suspend fun getAll(): List<ArtifactEntity>

    @Query("SELECT * FROM artifacts WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ArtifactEntity?

    @Query("SELECT * FROM artifacts WHERE LOWER(fileName) = LOWER(:fileName) LIMIT 1")
    suspend fun getByFileName(fileName: String): ArtifactEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(artifact: ArtifactEntity): Long

    @Update
    suspend fun update(artifact: ArtifactEntity)

    @Query("DELETE FROM artifacts WHERE id = :id")
    suspend fun deleteById(id: Long)
}


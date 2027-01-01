package com.example.data

import com.example.data.local.ArtifactDao
import com.example.data.local.ArtifactEntity
import com.example.data.local.ArtifactStorage
import com.example.data.local.LocalModelDao
import com.example.data.local.LocalModelEntity
import com.example.data.local.PromptSnippetDao
import com.example.data.local.PromptSnippetEntity
import com.example.data.local.RequestLogDao
import com.example.data.local.RequestLogEntity
import com.example.data.local.TerminalDao
import com.example.data.local.TerminalEntryEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class OllaNodeRepository(
    private val modelDao: LocalModelDao,
    private val terminalDao: TerminalDao,
    private val snippetDao: PromptSnippetDao,
    private val logDao: RequestLogDao,
    private val artifactDao: ArtifactDao? = null,
    private val artifactStorage: ArtifactStorage? = null
) {
    // Models
    val models: Flow<List<LocalModelEntity>> = modelDao.observeAll()
    suspend fun getAllModels(): List<LocalModelEntity> = modelDao.getAll()
    suspend fun getModelById(id: Long): LocalModelEntity? = modelDao.getById(id)
    suspend fun getModelByName(name: String): LocalModelEntity? = modelDao.getByName(name)
    suspend fun getLoadedModel(): LocalModelEntity? = modelDao.getLoaded()
    suspend fun upsertModel(model: LocalModelEntity): Long = modelDao.insert(model)
    suspend fun markLoadedModel(id: Long) = modelDao.setLoadedModel(id)
    suspend fun clearLoadedModelFlags() = modelDao.clearLoadedFlags()
    suspend fun deleteModel(id: Long) = modelDao.deleteById(id)

    // Terminal
    fun observeTerminal(sessionId: String = "default"): Flow<List<TerminalEntryEntity>> =
        terminalDao.observeSession(sessionId)

    suspend fun getTerminalHistory(sessionId: String = "default"): List<TerminalEntryEntity> =
        terminalDao.getSession(sessionId)

    suspend fun addTerminalEntry(entry: TerminalEntryEntity): Long = terminalDao.insert(entry)
    suspend fun updateTerminalEntry(entry: TerminalEntryEntity) = terminalDao.update(entry)
    suspend fun clearTerminal(sessionId: String = "default") = terminalDao.clearSession(sessionId)

    // Snippets
    val snippets: Flow<List<PromptSnippetEntity>> = snippetDao.observeAll()
    suspend fun addSnippet(snippet: PromptSnippetEntity): Long = snippetDao.insert(snippet)
    suspend fun deleteSnippet(id: Long) = snippetDao.deleteById(id)

    suspend fun seedDefaultSnippetsIfNeeded() {
        if (snippetDao.count() == 0) {
            val defaults = listOf(
                PromptSnippetEntity(
                    title = "Zusammenfassen",
                    commandAlias = "sum",
                    content = "Fasse folgenden Text in 5 prägnanten Stichpunkten auf Deutsch zusammen:\n\n"
                ),
                PromptSnippetEntity(
                    title = "Code-Review",
                    commandAlias = "rev",
                    content = "Prüfe den folgenden Code auf Bugs, Sicherheitsrisiken und Verbesserungsmöglichkeiten. Antworte kurz und konkret:\n\n"
                ),
                PromptSnippetEntity(
                    title = "Shell-Befehl",
                    commandAlias = "sh",
                    content = "Gib mir den passenden Linux/Bash-Befehl und eine einzeilige Erklärung für: "
                ),
                PromptSnippetEntity(
                    title = "EN ↔ DE Übersetzen",
                    commandAlias = "tr",
                    content = "Übersetze den folgenden Text präzise und natürlich ins Deutsche (bzw. ins Englische, falls er bereits Deutsch ist):\n\n"
                )
            )
            defaults.forEach { snippetDao.insert(it) }
        }
    }

    // Logs
    fun observeLogs(limit: Int = 300): Flow<List<RequestLogEntity>> = logDao.observeRecent(limit)
    suspend fun getRecentLogs(limit: Int = 100): List<RequestLogEntity> = logDao.getRecent(limit)

    suspend fun recordLog(log: RequestLogEntity) {
        logDao.insert(log)
        logDao.trim(500)
    }

    suspend fun clearLogs() = logDao.clearAll()

    // Artifacts
    fun observeArtifacts(): Flow<List<ArtifactEntity>> =
        artifactDao?.observeAll() ?: kotlinx.coroutines.flow.flowOf(emptyList())

    suspend fun getAllArtifacts(): List<ArtifactEntity> = artifactDao?.getAll().orEmpty()

    suspend fun getArtifactById(id: Long): ArtifactEntity? = artifactDao?.getById(id)

    suspend fun getArtifactByName(fileName: String): ArtifactEntity? {
        val safe = ArtifactStorage.sanitizeFileName(fileName)
        return artifactDao?.getByFileName(safe) ?: artifactDao?.getByFileName(fileName.trim())
    }

    suspend fun saveArtifact(
        fileName: String,
        content: String,
        sourceTool: String = "manual"
    ): ArtifactEntity = withContext(Dispatchers.IO) {
        val dao = requireNotNull(artifactDao) { "ArtifactDao nicht initialisiert" }
        val storage = requireNotNull(artifactStorage) { "ArtifactStorage nicht initialisiert" }
        val stored = storage.writeArtifactFile(fileName, content)
        val now = System.currentTimeMillis()
        val existing = dao.getByFileName(stored.fileName)
        if (existing != null) {
            val updated = existing.copy(
                mimeType = stored.mimeType,
                extension = stored.extension,
                sizeBytes = stored.sizeBytes,
                sourceTool = sourceTool,
                storagePath = stored.storagePath,
                updatedAt = now
            )
            dao.update(updated)
            updated
        } else {
            val entity = ArtifactEntity(
                fileName = stored.fileName,
                mimeType = stored.mimeType,
                extension = stored.extension,
                sizeBytes = stored.sizeBytes,
                sourceTool = sourceTool,
                storagePath = stored.storagePath,
                createdAt = now,
                updatedAt = now
            )
            val id = dao.insert(entity)
            entity.copy(id = id)
        }
    }

    suspend fun updateArtifactContent(id: Long, newFileName: String, newContent: String): ArtifactEntity? =
        withContext(Dispatchers.IO) {
            val dao = artifactDao ?: return@withContext null
            val storage = artifactStorage ?: return@withContext null
            val existing = dao.getById(id) ?: return@withContext null
            val safeNew = ArtifactStorage.sanitizeFileName(newFileName)
            val updated = if (safeNew.equals(existing.fileName, ignoreCase = false)) {
                val bytes = storage.writeAtPath(existing.storagePath, newContent)
                existing.copy(sizeBytes = bytes, updatedAt = System.currentTimeMillis())
            } else {
                val stored = storage.writeArtifactFile(safeNew, newContent)
                if (stored.storagePath != existing.storagePath) {
                    storage.deleteFile(existing.storagePath)
                }
                existing.copy(
                    fileName = stored.fileName,
                    mimeType = stored.mimeType,
                    extension = stored.extension,
                    sizeBytes = stored.sizeBytes,
                    storagePath = stored.storagePath,
                    updatedAt = System.currentTimeMillis()
                )
            }
            dao.update(updated)
            updated
        }

    suspend fun readArtifactContent(artifact: ArtifactEntity): String = withContext(Dispatchers.IO) {
        artifactStorage?.readContent(artifact.storagePath).orEmpty()
    }

    suspend fun deleteArtifact(id: Long): Boolean = withContext(Dispatchers.IO) {
        val dao = artifactDao ?: return@withContext false
        val storage = artifactStorage ?: return@withContext false
        val existing = dao.getById(id) ?: return@withContext false
        storage.deleteFile(existing.storagePath)
        dao.deleteById(id)
        true
    }
}


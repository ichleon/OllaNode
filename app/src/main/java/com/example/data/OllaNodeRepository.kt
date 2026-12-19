package com.example.data

import com.example.data.local.LocalModelDao
import com.example.data.local.LocalModelEntity
import com.example.data.local.PromptSnippetDao
import com.example.data.local.PromptSnippetEntity
import com.example.data.local.RequestLogDao
import com.example.data.local.RequestLogEntity
import com.example.data.local.TerminalDao
import com.example.data.local.TerminalEntryEntity
import kotlinx.coroutines.flow.Flow

class OllaNodeRepository(
    private val modelDao: LocalModelDao,
    private val terminalDao: TerminalDao,
    private val snippetDao: PromptSnippetDao,
    private val logDao: RequestLogDao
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
}

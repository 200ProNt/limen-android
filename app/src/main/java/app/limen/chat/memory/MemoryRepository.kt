package app.limen.chat.memory

import app.limen.chat.database.Memory
import app.limen.chat.database.MemoryDao

class MemoryRepository(private val dao: MemoryDao) {
    val items = dao.observe()
    suspend fun forPrompt(project: Long? = null): List<Memory> = dao.scoped(project)

    suspend fun save(id: Long?, text: String, project: Long? = null) {
        val content = text.trim()
        require(content.isNotEmpty() && content.length <= 4000) {
            "Воспоминание должно содержать от 1 до 4000 символов."
        }
        if (id == null) dao.insert(Memory(content = content, projectId = project))
        else dao.edit(id, content, System.currentTimeMillis())
    }

    suspend fun delete(id: Long) = dao.delete(id)
}

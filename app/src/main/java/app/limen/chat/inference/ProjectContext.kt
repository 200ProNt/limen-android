package app.limen.chat.inference

import app.limen.chat.database.ChatDao
import app.limen.chat.database.Project
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.PriorityQueue

private data class Passage(val score: Int, val id: Long, val text: String)

// Rank short passages locally. Never include a model's private reasoning or a different project.
internal suspend fun ChatDao.projectContext(project: Project, chat: Long?, question: String, limit: Int): List<String> =
    withContext(Dispatchers.Default) {
        if (!project.shareHistory || limit == 0) return@withContext emptyList()
        val terms = Regex("[\\p{L}\\p{N}]{3,}").findAll(question.lowercase())
            .map { it.value.take(6) }.distinct().take(24).toList()
        val rank = compareBy<Passage> { it.score }.thenBy { it.id }
        val best = PriorityQueue(rank)
        var before = Long.MAX_VALUE
        while (true) {
            val page = excerpts(project.id, chat ?: 0, before)
            if (page.isEmpty()) break
            before = page.last().id
            for (row in page) {
                row.content.chunked(560) { fragment ->
                    val lower = fragment.toString().lowercase()
                    val score = terms.count { it in lower }
                    val author = if (row.role == "user") "Пользователь" else "Ассистент"
                    best.add(Passage(score, row.id, "«${row.title}» · $author: $fragment"))
                    if (best.size > minOf(limit * 2, 80)) best.remove()
                }
            }
        }
        best.sortedWith(rank.reversed()).map { it.text }
    }

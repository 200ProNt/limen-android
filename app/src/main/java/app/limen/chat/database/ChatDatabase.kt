package app.limen.chat.database

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "projects")
data class Project(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val instructions: String = "",
    val shareHistory: Boolean = true,
)

data class Excerpt(val id: Long, val title: String, val role: String, val content: String)

@Entity(tableName = "chats", indices = [Index("projectId")],
    foreignKeys = [ForeignKey(entity = Project::class, parentColumns = ["id"], childColumns = ["projectId"], onDelete = ForeignKey.SET_NULL)])
data class Chat(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String = "Новый чат",
    val model: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val searchTitle: String = title.lowercase(),
    @ColumnInfo(defaultValue = "0") val pinned: Boolean = false,
    val projectId: Long? = null,
)

@Entity(
    tableName = "messages",
    foreignKeys = [ForeignKey(entity = Chat::class, parentColumns = ["id"], childColumns = ["chatId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["chatId", "id"])],
)
data class Message(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val chatId: Long,
    val role: String,
    val content: String,
    val reasoning: String = "",
    val model: String = "",
    val status: String = "complete",
    val issue: String = "",
    val elapsedMs: Long? = null,
    val promptTokens: Int? = null,
    val completionTokens: Int? = null,
    val totalTokens: Int? = null,
    val searchContent: String = content.lowercase(),
)

@Entity(tableName = "memories", indices = [Index("projectId")],
    foreignKeys = [ForeignKey(entity = Project::class, parentColumns = ["id"], childColumns = ["projectId"], onDelete = ForeignKey.CASCADE)])
data class Memory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val content: String,
    val updatedAt: Long = System.currentTimeMillis(),
    val projectId: Long? = null,
)

@Dao
interface ChatDao {
    @Query("SELECT * FROM projects ORDER BY id DESC")
    fun projects(): Flow<List<Project>>

    @Query("SELECT * FROM projects ORDER BY id")
    suspend fun allProjects(): List<Project>

    @Query("SELECT * FROM projects WHERE id = :id")
    suspend fun project(id: Long): Project?

    @Insert suspend fun insertProject(project: Project): Long
    @Update suspend fun updateProject(project: Project)

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun deleteProject(id: Long)

    @Query("UPDATE chats SET projectId = :project WHERE id = :id")
    suspend fun move(id: Long, project: Long?)

    @Query("""SELECT m.id, c.title, m.role, m.content FROM messages m
        JOIN chats c ON c.id = m.chatId
        WHERE c.projectId = :project AND c.id != :current AND m.status = 'complete' AND m.id < :before
        ORDER BY m.id DESC LIMIT 16""")
    suspend fun excerpts(project: Long, current: Long, before: Long): List<Excerpt>

    @Query("SELECT * FROM chats ORDER BY id")
    suspend fun list(): List<Chat>

    @Query("SELECT * FROM chats ORDER BY pinned DESC, updatedAt DESC, id DESC")
    fun chats(): Flow<List<Chat>>

    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY id")
    fun messages(chatId: Long): Flow<List<Message>>

    @Query("SELECT * FROM chats WHERE id = :id")
    suspend fun chat(id: Long): Chat?

    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY id")
    suspend fun transcript(chatId: Long): List<Message>

    @Query("""
        SELECT * FROM chats AS c
        WHERE instr(c.searchTitle, :query) > 0
           OR EXISTS (
             SELECT 1 FROM messages AS m WHERE m.chatId = c.id
             AND instr(m.searchContent, :query) > 0
           )
        ORDER BY c.pinned DESC, c.updatedAt DESC, c.id DESC
    """)
    fun search(query: String): Flow<List<Chat>>

    @Insert suspend fun insertChat(chat: Chat): Long
    @Insert suspend fun insertMessage(message: Message): Long
    @Update suspend fun updateMessage(message: Message)

    @Query("UPDATE chats SET pinned = :pinned WHERE id = :id")
    suspend fun pin(id: Long, pinned: Boolean)

    @Query("UPDATE chats SET title = :title, searchTitle = :searchTitle WHERE id = :id")
    suspend fun rename(id: Long, title: String, searchTitle: String = title.lowercase())

    @Query("UPDATE chats SET model = :model WHERE id = :id")
    suspend fun model(id: Long, model: String)

    @Query("UPDATE chats SET updatedAt = :now WHERE id = :id")
    suspend fun touch(id: Long, now: Long)

    @Query("DELETE FROM chats WHERE id = :id")
    suspend fun deleteChat(id: Long)

    @Query("DELETE FROM messages WHERE chatId = :chatId AND id > :after")
    suspend fun truncate(chatId: Long, after: Long)

    @Query("UPDATE messages SET status = 'stopped' WHERE status = 'streaming'")
    suspend fun recoverInterrupted()
}

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memories WHERE projectId IS :project ORDER BY updatedAt DESC, id DESC")
    suspend fun scoped(project: Long?): List<Memory>

    @Query("""INSERT INTO memories(content, updatedAt, projectId)
        SELECT :text, :now, :project WHERE NOT EXISTS
        (SELECT 1 FROM memories WHERE projectId IS :project AND content = :text)
        AND EXISTS (SELECT 1 FROM chats WHERE id = :chat AND projectId IS :project)""")
    suspend fun rememberOnce(text: String, now: Long, project: Long?, chat: Long): Long

    @Query("UPDATE memories SET content = :text, updatedAt = :now WHERE id = :id")
    suspend fun edit(id: Long, text: String, now: Long)

    @Query("SELECT * FROM memories ORDER BY updatedAt DESC, id DESC")
    fun observe(): Flow<List<Memory>>

    @Query("SELECT * FROM memories ORDER BY updatedAt DESC, id DESC")
    suspend fun list(): List<Memory>

    @Insert suspend fun insert(memory: Memory)
    @Update suspend fun update(memory: Memory)

    @Query("DELETE FROM memories WHERE id = :id")
    suspend fun delete(id: Long)
}

@Database(entities = [Chat::class, Message::class, Memory::class, Project::class], version = 3,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)])
abstract class ChatDatabase : RoomDatabase() {
    abstract fun chats(): ChatDao
    abstract fun memories(): MemoryDao

    companion object {
        fun open(context: Context) =
            Room.databaseBuilder(context, ChatDatabase::class.java, "limen.db").build()
    }
}

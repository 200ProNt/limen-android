package app.limen.chat.database

import android.content.Context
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

@Entity(tableName = "chats")
data class Chat(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String = "Новый чат",
    val model: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val searchTitle: String = title.lowercase(),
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

@Entity(tableName = "memories")
data class Memory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val content: String,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Dao
interface ChatDao {
    @Query("SELECT * FROM chats ORDER BY updatedAt DESC, id DESC")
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
        ORDER BY c.updatedAt DESC, c.id DESC
    """)
    fun search(query: String): Flow<List<Chat>>

    @Insert suspend fun insertChat(chat: Chat): Long
    @Insert suspend fun insertMessage(message: Message): Long
    @Update suspend fun updateMessage(message: Message)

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
    @Query("SELECT * FROM memories ORDER BY updatedAt DESC, id DESC")
    fun observe(): Flow<List<Memory>>

    @Query("SELECT * FROM memories ORDER BY updatedAt DESC, id DESC")
    suspend fun list(): List<Memory>

    @Insert suspend fun insert(memory: Memory)
    @Update suspend fun update(memory: Memory)

    @Query("DELETE FROM memories WHERE id = :id")
    suspend fun delete(id: Long)
}

@Database(entities = [Chat::class, Message::class, Memory::class], version = 1)
abstract class ChatDatabase : RoomDatabase() {
    abstract fun chats(): ChatDao
    abstract fun memories(): MemoryDao

    companion object {
        fun open(context: Context) =
            Room.databaseBuilder(context, ChatDatabase::class.java, "limen.db").build()
    }
}


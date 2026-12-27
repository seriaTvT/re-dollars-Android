package mk.ry.redollars.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {
    /** The most recent [limit] messages, returned in ascending id order for display. */
    @Query("SELECT * FROM (SELECT * FROM messages ORDER BY id DESC LIMIT :limit) ORDER BY id ASC")
    fun observeRecent(limit: Int): Flow<List<MessageEntity>>

    @Upsert
    suspend fun upsertAll(items: List<MessageEntity>)

    // A delayed confirmation must not undo a more recent WS edit or deletion.
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertConfirmation(item: MessageEntity)

    @Query("SELECT MAX(id) FROM messages")
    suspend fun maxId(): Long?

    /** How many cached rows are older than [id] (paging: can we serve from cache?). */
    @Query("SELECT COUNT(*) FROM messages WHERE id < :id")
    suspend fun countOlderThan(id: Long): Int

    @Query("SELECT * FROM messages WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): MessageEntity?

    @Query("UPDATE messages SET isDeleted = 1 WHERE id = :id")
    suspend fun markDeleted(id: Long)

    @Query("DELETE FROM messages WHERE id < :id")
    suspend fun deleteBefore(id: Long)

    /** Atomically swap the cache for [items] (it fell too far behind the live tail). */
    @Transaction
    suspend fun replaceAll(items: List<MessageEntity>) {
        // Keep WS messages that arrived after the REST snapshot.
        deleteBefore(items.minOf { it.id })
        upsertAll(items)
    }
}

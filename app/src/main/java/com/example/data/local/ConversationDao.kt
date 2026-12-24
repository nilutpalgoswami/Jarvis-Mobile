package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface ConversationDao {
    @Query(
        "SELECT * FROM (SELECT * FROM conversation_messages ORDER BY id DESC LIMIT :limit) ORDER BY id ASC"
    )
    suspend fun getRecentMessages(limit: Int = 20): List<ConversationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: ConversationEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessages(messages: List<ConversationEntity>)

    @Query("DELETE FROM conversation_messages")
    suspend fun clearAll()
}

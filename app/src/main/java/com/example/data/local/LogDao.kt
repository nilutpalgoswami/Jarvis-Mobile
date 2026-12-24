package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface LogDao {
    @Query("SELECT * FROM (SELECT * FROM terminal_logs ORDER BY id DESC LIMIT :limit) ORDER BY id ASC")
    fun getRecentLogs(limit: Int = 100): Flow<List<LogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: LogEntity): Long

    @Query("DELETE FROM terminal_logs")
    suspend fun clearLogs()
}

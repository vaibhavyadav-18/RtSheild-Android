package com.example.scamdetector.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Data access object for scan history records.
 * All queries returning Flow automatically update on data changes.
 */
@Dao
interface ScanHistoryDao {

    @Query("SELECT * FROM scan_history ORDER BY timestamp DESC LIMIT :limit")
    fun getRecentScans(limit: Int = 50): Flow<List<ScanRecord>>

    @Query("SELECT COUNT(*) FROM scan_history")
    fun getTotalCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM scan_history WHERE isThreat = 1")
    fun getThreatCount(): Flow<Int>

    @Query("SELECT * FROM scan_history WHERE isThreat = 1 ORDER BY timestamp DESC LIMIT :limit")
    fun getRecentThreats(limit: Int = 20): Flow<List<ScanRecord>>

    @Query("SELECT * FROM scan_history WHERE timestamp > :sinceTimestamp ORDER BY timestamp DESC")
    fun getScansAfter(sinceTimestamp: Long): Flow<List<ScanRecord>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: ScanRecord): Long

    @Query("DELETE FROM scan_history WHERE timestamp < :beforeTimestamp")
    suspend fun deleteOlderThan(beforeTimestamp: Long): Int

    @Query("DELETE FROM scan_history")
    suspend fun deleteAll()
}

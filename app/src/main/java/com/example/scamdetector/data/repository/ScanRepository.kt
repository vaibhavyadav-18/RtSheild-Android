package com.example.scamdetector.data.repository

import com.example.scamdetector.data.db.ScanHistoryDao
import com.example.scamdetector.data.db.ScanRecord
import kotlinx.coroutines.flow.Flow

/**
 * Repository wrapping the ScanHistoryDao.
 * Provides clean API for ViewModels and Services.
 * Auto-prunes records older than 30 days on each insert.
 */
class ScanRepository(private val dao: ScanHistoryDao) {

    companion object {
        private const val PRUNE_DAYS = 30L
        private const val MS_PER_DAY = 86_400_000L
    }

    fun getRecentScans(limit: Int = 50): Flow<List<ScanRecord>> =
        dao.getRecentScans(limit)

    fun getTotalCount(): Flow<Int> =
        dao.getTotalCount()

    fun getThreatCount(): Flow<Int> =
        dao.getThreatCount()

    fun getRecentThreats(limit: Int = 20): Flow<List<ScanRecord>> =
        dao.getRecentThreats(limit)

    suspend fun insertScan(record: ScanRecord): Long {
        val id = dao.insert(record)
        // Auto-prune old records
        val cutoff = System.currentTimeMillis() - (PRUNE_DAYS * MS_PER_DAY)
        dao.deleteOlderThan(cutoff)
        return id
    }

    suspend fun clearHistory() {
        dao.deleteAll()
    }

    suspend fun pruneOlderThan(days: Int) {
        val cutoff = System.currentTimeMillis() - (days * MS_PER_DAY)
        dao.deleteOlderThan(cutoff)
    }
}

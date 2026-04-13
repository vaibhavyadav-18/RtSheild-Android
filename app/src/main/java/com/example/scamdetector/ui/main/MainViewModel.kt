package com.example.scamdetector.ui.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.scamdetector.RtShieldApp
import com.example.scamdetector.data.db.ScanRecord
import com.example.scamdetector.data.repository.ScanRepository
import com.example.scamdetector.detection.ml.ModelVersionManager
import com.example.scamdetector.service.ScamDetectionService
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

/**
 * ViewModel for MainActivity.
 * Exposes reactive state for service status, scan history, and stats.
 */
class MainViewModel : ViewModel() {

    private val app = RtShieldApp.getInstance()
    private val repository = ScanRepository(app.database.scanHistoryDao())
    private val modelVersionManager = ModelVersionManager(app)

    /** Current service state. */
    val serviceState: StateFlow<ScamDetectionService.ServiceState> =
        ScamDetectionService.serviceState

    /** Pipeline state (for live status text). */
    val pipelineState = ScamDetectionService.pipelineState

    /** Recent scan history (last 50). */
    val scanHistory: StateFlow<List<ScanRecord>> =
        repository.getRecentScans(50)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Total scan count. */
    val totalScans: StateFlow<Int> =
        repository.getTotalCount()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    /** Total threat count. */
    val totalThreats: StateFlow<Int> =
        repository.getThreatCount()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    /** Model info for display. */
    val modelInfo: ModelVersionManager.ModelInfo
        get() = modelVersionManager.modelInfo

    /** Clear all scan history. */
    fun clearHistory() {
        viewModelScope.launch {
            repository.clearHistory()
        }
    }
}

package app.event_scope.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.event_scope.core.model.Dashboard
import app.event_scope.core.model.DashboardRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Settings → default dashboard: the database flag is the single source of truth. */
@HiltViewModel
class SettingsViewModel @Inject constructor(private val dashboards: DashboardRepository) : ViewModel() {
    val all: StateFlow<List<Dashboard>> = dashboards.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setDefault(id: String) { viewModelScope.launch { dashboards.setDefault(id) } }
}

package tw.aidaris.anyqr.ui.sellers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import tw.aidaris.anyqr.data.db.SellerEntity
import tw.aidaris.anyqr.data.repo.SellerRepository
import javax.inject.Inject

data class SellersUiState(
    val query: String = "",
    val items: List<SellerEntity> = emptyList(),
)

@HiltViewModel
class SellersViewModel @Inject constructor(
    private val repo: SellerRepository,
) : ViewModel() {

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    val state: StateFlow<SellersUiState> = combine(repo.observeAll(), _query) { all, q ->
        val filtered = if (q.isBlank()) all
        else all.filter { it.name.contains(q, ignoreCase = true) || it.taxId.contains(q) }
        SellersUiState(query = q, items = filtered)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SellersUiState())

    fun setQuery(q: String) { _query.value = q }

    fun rename(taxId: String, name: String) = viewModelScope.launch {
        if (name.isNotBlank()) repo.rename(taxId, name.trim())
    }

    fun delete(taxId: String) = viewModelScope.launch { repo.delete(taxId) }
}

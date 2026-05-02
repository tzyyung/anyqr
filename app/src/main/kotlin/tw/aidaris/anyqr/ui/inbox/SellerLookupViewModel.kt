package tw.aidaris.anyqr.ui.inbox

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import tw.aidaris.anyqr.data.repo.SellerRepository
import javax.inject.Inject

@HiltViewModel
class SellerLookupViewModel @Inject constructor(
    private val repo: SellerRepository,
) : ViewModel() {

    private val _name = MutableStateFlow<String?>(null)
    val name: StateFlow<String?> = _name.asStateFlow()

    private var currentJob: kotlinx.coroutines.Job? = null

    fun observe(taxId: String) {
        currentJob?.cancel()
        currentJob = viewModelScope.launch {
            repo.observeByTaxId(taxId).collect { entity ->
                _name.value = entity?.name
            }
        }
    }

    fun rename(taxId: String, name: String) = viewModelScope.launch {
        repo.rename(taxId, name)
    }
}

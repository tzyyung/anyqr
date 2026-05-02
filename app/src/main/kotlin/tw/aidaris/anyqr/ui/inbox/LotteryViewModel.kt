package tw.aidaris.anyqr.ui.inbox

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import tw.aidaris.anyqr.data.lottery.LotteryPeriod
import tw.aidaris.anyqr.data.lottery.LotteryService
import tw.aidaris.anyqr.data.lottery.matchInvoice
import javax.inject.Inject

data class LotteryResult(
    val checking: Boolean = false,
    val ntdWon: Long? = null,         // null=not yet checked or no period; 0=no win; >0=won
    val periodCode: String? = null,
    val errorMessage: String? = null,
)

@HiltViewModel
class LotteryViewModel @Inject constructor(
    private val service: LotteryService,
) : ViewModel() {

    private val _state = MutableStateFlow(LotteryResult())
    val state: StateFlow<LotteryResult> = _state.asStateFlow()

    /** Look up [invoiceNumberWithDash] (e.g. "AB-12345678") for the [periodCode]. */
    fun check(invoiceNumberWithDash: String, periodCode: String) {
        val digits = invoiceNumberWithDash.substringAfter('-').filter { it.isDigit() }
        if (digits.length != 8) {
            _state.value = LotteryResult(errorMessage = "發票號碼格式不正確")
            return
        }
        _state.value = LotteryResult(checking = true)
        viewModelScope.launch {
            val periods = runCatching { service.fetchPeriods() }
                .onFailure {
                    _state.value = LotteryResult(errorMessage = "網路錯誤：${it.message}")
                    return@launch
                }
                .getOrThrow()
            val match: LotteryPeriod? = periods.firstOrNull { it.period == periodCode }
            if (match == null) {
                _state.value = LotteryResult(
                    errorMessage = "尚未開獎或不在公開資料中（期別 $periodCode）",
                    periodCode = periodCode,
                )
                return@launch
            }
            val ntd = matchInvoice(digits, match)
            _state.value = LotteryResult(ntdWon = ntd, periodCode = periodCode)
        }
    }

    fun clear() { _state.value = LotteryResult() }
}

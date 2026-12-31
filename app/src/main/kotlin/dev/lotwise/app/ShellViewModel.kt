package dev.lotwise.app

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.lotwise.core.data.MarketRepository
import javax.inject.Inject
import kotlin.time.Instant
import kotlinx.coroutines.flow.StateFlow

/** What the app shows around the screens, whatever is open. */
internal data class ShellUiState(
    /** The time of the last prices, while the link is down. Null while they are live. */
    val pricesFrom: Instant? = null,
)

@HiltViewModel
class ShellViewModel @Inject constructor(repository: MarketRepository) : ViewModel() {
    internal val uiState: StateFlow<ShellUiState> get() = TODO()
}

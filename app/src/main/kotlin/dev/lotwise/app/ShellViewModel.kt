package dev.lotwise.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.lotwise.core.data.MarketRepository
import javax.inject.Inject
import kotlin.time.Instant
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** What the app shows around the screens, whatever is open. */
internal data class ShellUiState(
    /** The time of the last prices, while the link is down. Null while they are live or unknown. */
    val pricesFrom: Instant? = null,
)

@HiltViewModel
class ShellViewModel @Inject constructor(repository: MarketRepository) : ViewModel() {
    /**
     * It changes only with the link, and not with every price.
     *
     * The app collects it while it is visible, and that also keeps the prices. Without a collector,
     * the market forgets them. After a longer visit to another tab, the list would then load again
     * and lose its place.
     */
    internal val uiState: StateFlow<ShellUiState> = repository.quotes
        .map { (prices, downSince) ->
            ShellUiState(pricesFrom = downSince.takeIf { prices != null })
        }
        .stateIn(
            viewModelScope,
            // Not with the old state after longer in the background: the link can be up by then.
            SharingStarted.WhileSubscribed(5_000, replayExpirationMillis = 0),
            ShellUiState(),
        )
}

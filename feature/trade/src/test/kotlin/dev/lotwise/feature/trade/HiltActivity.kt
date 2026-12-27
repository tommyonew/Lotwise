package dev.lotwise.feature.trade

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import dagger.hilt.android.ViewModelLifecycle
import dagger.hilt.android.components.ViewModelComponent
import dagger.hilt.android.internal.builders.ViewModelComponentBuilder
import dagger.hilt.android.internal.lifecycle.HiltViewModelFactory.ViewModelFactoriesEntryPoint
import dagger.hilt.android.internal.lifecycle.HiltWrapper_HiltViewModelFactory_ActivityCreatorEntryPoint
import dagger.hilt.internal.GeneratedComponent
import dev.lotwise.core.data.MarketRepository
import dev.lotwise.core.data.OrderRepository
import dev.lotwise.core.model.Side
import javax.inject.Provider

/**
 * Stands in for the activity of `:app`, from which `hiltViewModel()` gets its view models.
 *
 * A test of a feature cannot run Hilt itself: that would build the real repositories, and they need
 * the exchange. So this is the part of the generated code that creates the view models of the two
 * tickets.
 */
class HiltActivity(
    context: Context,
    private val market: MarketRepository,
    private val orders: OrderRepository,
) : ComponentActivity(),
    GeneratedComponent,
    HiltWrapper_HiltViewModelFactory_ActivityCreatorEntryPoint,
    ViewModelComponentBuilder,
    ViewModelComponent,
    ViewModelFactoriesEntryPoint {
    private lateinit var savedState: SavedStateHandle

    init {
        attachBaseContext(context)
    }

    override fun getViewModelKeys(): Map<Class<*>, Boolean> =
        mapOf(TicketViewModel::class.java to true, AmendViewModel::class.java to true)

    override fun getViewModelComponentBuilder() = this

    override fun savedStateHandle(handle: SavedStateHandle) = apply { savedState = handle }

    override fun viewModelLifecycle(lifecycle: ViewModelLifecycle) = this

    override fun build() = this

    override fun getHiltViewModelMap(): Map<Class<*>, Provider<ViewModel>> = emptyMap()

    override fun getHiltViewModelAssistedMap(): Map<Class<*>, Any> {
        val ticket = object : TicketViewModel.Factory {
            override fun create(code: String, side: Side, price: Int?) =
                TicketViewModel(code, side, price, savedState, market, orders)
        }
        val amend = object : AmendViewModel.Factory {
            override fun create(id: String) = AmendViewModel(id, savedState, market, orders)
        }
        return mapOf(TicketViewModel::class.java to ticket, AmendViewModel::class.java to amend)
    }
}

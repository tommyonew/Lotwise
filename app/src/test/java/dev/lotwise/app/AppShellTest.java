package dev.lotwise.app;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import dagger.hilt.android.testing.BindValue;
import dagger.hilt.android.testing.HiltAndroidRule;
import dagger.hilt.android.testing.HiltAndroidTest;
import dagger.hilt.android.testing.HiltTestApplication;
import dagger.hilt.android.testing.UninstallModules;
import dev.lotwise.core.data.DataModule;
import dev.lotwise.core.data.LotwiseDatabase;
import dev.lotwise.core.data.MarketRepository;
import dev.lotwise.core.data.OrderRepository;
import dev.lotwise.core.data.ProcessScope;
import kotlinx.coroutines.CoroutineScope;
import org.junit.Rule;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

/**
 * Runs the {@link AppShellCases} with their market and orders instead of the real ones.
 *
 * <p>This is Java because the module of :core:data is internal there, and Kotlin does not let :app
 * name it.
 */
@HiltAndroidTest
@UninstallModules(DataModule.class)
@Config(application = HiltTestApplication.class)
@RunWith(AndroidJUnit4.class)
public final class AppShellTest extends AppShellCases {
    @Rule public final HiltAndroidRule hilt = new HiltAndroidRule(this);

    @BindValue final MarketRepository boundMarket = getMarket();

    @BindValue final OrderRepository boundOrders = getOrders();

    // Hilt wants these two because of DataInternals. Nothing in this test asks for them.
    @BindValue @ProcessScope final CoroutineScope unusedScope = null;

    @BindValue final LotwiseDatabase unusedDatabase = null;
}

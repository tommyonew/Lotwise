package dev.lotwise.app;

import dagger.hilt.EntryPoint;
import dagger.hilt.InstallIn;
import dagger.hilt.components.SingletonComponent;
import dev.lotwise.core.data.LotwiseDatabase;
import dev.lotwise.core.data.ProcessScope;
import kotlinx.coroutines.CoroutineScope;

/**
 * What a test has to end, because the app only ends it together with the process.
 *
 * <p>This is Java because some of it is internal to :core:data, and Kotlin does not let :app name
 * that.
 */
@EntryPoint
@InstallIn(SingletonComponent.class)
public interface DataInternals {
    @AppScope
    CoroutineScope appScope();

    @ProcessScope
    CoroutineScope dataScope();

    LotwiseDatabase database();

    default void closeDatabase() {
        database().close();
    }
}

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
 * <p>This is Java because both are internal to :core:data, and Kotlin does not let :app name them.
 */
@EntryPoint
@InstallIn(SingletonComponent.class)
public interface DataInternals {
    @ProcessScope
    CoroutineScope scope();

    LotwiseDatabase database();

    default void closeDatabase() {
        database().close();
    }
}

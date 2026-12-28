package dev.lotwise.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dagger.hilt.android.AndroidEntryPoint
import dev.lotwise.core.exchange.FaultControl
import dev.lotwise.core.ui.LotwiseTheme
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    internal lateinit var work: AppWork

    @Inject
    internal lateinit var faults: FaultControl

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        lifecycle.addObserver(work)
        setContent {
            LotwiseTheme { LotwiseApp(faults::dropLink, faults::loseNextReply) }
        }
    }
}

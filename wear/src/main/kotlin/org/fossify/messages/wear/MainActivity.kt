package org.fossify.messages.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import org.fossify.messages.wear.sync.WearSync
import org.fossify.messages.wear.ui.navigation.WearNavigation
import org.fossify.messages.wear.ui.theme.FossifyWearTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Bring the servant sync runtime up; it connects to the relay over the watch's own network.
        WearSync.start(applicationContext)
        setContent {
            FossifyWearTheme {
                WearNavigation()
            }
        }
    }
}

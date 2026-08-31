package org.fossify.messages.wear.ui.components

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.TimeText

/**
 * Fossify-branded Wear scaffold: [AppScaffold] with a clock ([TimeText]) and digital-crown / rotating
 * bezel scrolling wired to the screen's list. Mirrors the Session port's scaffold so every screen
 * gets consistent Wear behavior.
 */
@Composable
fun FossifyWearScaffold(
    listState: ScalingLazyListState? = null,
    content: @Composable () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    AppScaffold(timeText = { TimeText() }) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (listState != null) {
                        Modifier.onRotaryScrollEvent { event ->
                            listState.dispatchRawDelta(-event.verticalScrollPixels)
                            true
                        }
                    } else {
                        Modifier
                    }
                )
                .focusRequester(focusRequester)
                .focusable(),
        ) {
            content()
        }
    }
}

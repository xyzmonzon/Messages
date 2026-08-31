package org.fossify.messages.wear.ui.conversations

import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import org.fossify.messages.wear.data.WearMessageEntity
import org.fossify.messages.wear.sync.WearSync
import org.fossify.messages.wear.ui.components.FossifyWearScaffold
import org.fossify.messages.wear.ui.theme.FossifyWearColors

/**
 * A single conversation: message bubbles (received left, sent right) plus an inline reply field. On
 * open it asks the phone to page this thread's history and marks it read. Reply uses an Android
 * [EditText] (system IME → keyboard/voice/handwriting) because Compose's text field has a known
 * rendering bug inside a Wear ScalingLazyColumn — the same choice the Session port made.
 */
@Composable
fun ConversationScreen(threadKey: String) {
    val messages by WearSync.messages(threadKey).collectAsStateWithLifecycle(initialValue = emptyList())
    val listState = rememberScalingLazyListState()

    LaunchedEffect(threadKey) { WearSync.openThread(threadKey) }
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.scrollToItem(messages.size)
    }

    FossifyWearScaffold(listState = listState) {
        ScalingLazyColumn(
            modifier = Modifier.fillMaxWidth(),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (messages.isEmpty()) {
                item {
                    Text(
                        text = "Loading…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(items = messages, key = { it.id }) { msg ->
                MessageBubble(msg)
            }
            item {
                ReplyField(onSend = { body -> WearSync.sendText(threadKey, body) })
            }
        }
    }
}

@Composable
private fun MessageBubble(msg: WearMessageEntity) {
    val outgoing = !msg.incoming
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (outgoing) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.82f)
                .background(
                    color = when {
                        msg.status == "failed" -> MaterialTheme.colorScheme.error
                        outgoing -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.secondaryContainer
                    },
                    shape = RoundedCornerShape(14.dp),
                )
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text(
                text = msg.body,
                style = MaterialTheme.typography.bodyMedium,
                color = if (outgoing) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun ReplyField(onSend: (String) -> Unit) {
    val accent = FossifyWearColors.Accent.toArgb()
    val textColor = FossifyWearColors.Text.toArgb()
    val hintColor = FossifyWearColors.TextMuted.toArgb()
    val panel = FossifyWearColors.Panel2.toArgb()

    Box(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
        AndroidView(
            modifier = Modifier.fillMaxWidth(),
            factory = { ctx ->
                EditText(ctx).apply {
                    hint = "Reply"
                    setTextColor(textColor)
                    setHintTextColor(hintColor)
                    setBackgroundColor(panel)
                    highlightColor = accent
                    textSize = 15f
                    setPadding(28, 20, 28, 20)
                    // Single-line so the watch keyboard's action key is "Send" (a multi-line field
                    // offers a newline instead, and there's no separate send button on the watch).
                    inputType = android.text.InputType.TYPE_CLASS_TEXT
                    maxLines = 1
                    isSingleLine = true
                    imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_FULLSCREEN
                    setOnEditorActionListener { v, actionId, _ ->
                        if (actionId == EditorInfo.IME_ACTION_SEND) {
                            val body = v.text.toString().trim()
                            if (body.isNotEmpty()) {
                                onSend(body)
                                v.text = null
                            }
                            true
                        } else {
                            false
                        }
                    }
                }
            },
        )
    }
}

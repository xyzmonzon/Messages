package org.fossify.messages.wear.ui.navigation

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import org.fossify.messages.wear.ui.conversations.ConversationListScreen
import org.fossify.messages.wear.ui.conversations.ConversationScreen

/**
 * Top-level Wear navigation: the conversation list, swiping into a thread. Swipe-to-dismiss (the Wear
 * back gesture) returns from a thread to the list.
 */
@Composable
fun WearNavigation() {
    val navController = rememberSwipeDismissableNavController()

    SwipeDismissableNavHost(navController = navController, startDestination = "list") {
        composable("list") {
            ConversationListScreen(
                onOpenThread = { threadKey ->
                    navController.navigate("thread/${Uri.encode(threadKey)}")
                },
            )
        }
        composable(
            route = "thread/{threadKey}",
            arguments = listOf(navArgument("threadKey") { type = NavType.StringType }),
        ) { entry ->
            val threadKey = Uri.decode(entry.arguments?.getString("threadKey") ?: "")
            ConversationScreen(threadKey = threadKey)
        }
    }
}

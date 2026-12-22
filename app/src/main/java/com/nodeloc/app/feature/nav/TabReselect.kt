package com.nodeloc.app.feature.nav

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/**
 * The tab that is already showing was tapped again.
 *
 * The bar cannot reach a screen's list — each one is held inside its own
 * composable — so it says what happened and the screen on show decides what
 * that means: back to the top, or, already there, a fresh load.
 */
object TabReselect {
    // No replay: a tap made while another tab was showing has nobody to
    // answer it, and must not be answered later.
    private val taps = MutableSharedFlow<TabItem>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val events: SharedFlow<TabItem> = taps

    fun fire(tab: TabItem) {
        taps.tryEmit(tab)
    }
}

@Composable
fun OnTabReselected(tab: TabItem, action: suspend () -> Unit) {
    val current by rememberUpdatedState(action)
    LaunchedEffect(tab) {
        TabReselect.events.collect { if (it == tab) current() }
    }
}

/**
 * To the top, without animating past every row on the way: from far down, a
 * jump to just below the top and a glide over the last few.
 */
suspend fun LazyListState.glideToTop() {
    if (firstVisibleItemIndex > GLIDE_ROWS) scrollToItem(GLIDE_ROWS)
    animateScrollToItem(0)
}

val LazyListState.isAtTop: Boolean
    get() = firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0

private const val GLIDE_ROWS = 6

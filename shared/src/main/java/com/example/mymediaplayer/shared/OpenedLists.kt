package com.example.mymediaplayer.shared

import android.support.v4.media.MediaBrowserCompat.MediaItem

/**
 * Tells when Android Auto opens a list from the one it was showing.
 *
 * Android Auto 18.3 keeps the scroll position of the list it was showing, so the new one opens
 * part-way down (#570). An app can't scroll it, but a list of one row can only be at the top. So a
 * newly opened list is sent as its first row, then in full after [FULL_LIST_DELAY_MS].
 */
internal class OpenedLists {
    private var openable = emptySet<String>()
    private var showing: String? = null
    private var completing: String? = null

    /** Call just before Android Auto is asked to load [listId] again, for the rest of its rows. */
    @Synchronized
    fun askingForFullList(listId: String) {
        completing = listId
    }

    /** Call soon after. If the list was left, Android Auto never asks, and may open it afresh later. */
    @Synchronized
    fun stopWaitingForFullList() {
        completing = null
    }

    /**
     * Call with each list that is about to be sent. True if it was just opened from the last one,
     * and is long enough to scroll. False when going back, or when the same list is loaded again.
     */
    @Synchronized
    fun shouldStartWithFirstRow(listId: String, items: List<MediaItem>): Boolean {
        // The rest of a list that has been left already mustn't replace the one now showing.
        val isLeftList = completing == listId && showing != listId
        completing = null
        if (isLeftList) return false
        showing = listId
        val justOpened = listId in openable
        // The top level holds the tabs, which are shown side by side and not opened from a list.
        openable = if (listId == MyMusicService.ROOT_ID) emptySet()
        else items.filter { it.isBrowsable }.mapNotNullTo(HashSet()) { it.mediaId }
        return justOpened && items.size > ROWS_ALWAYS_ON_SCREEN
    }

    companion object {
        /** On the Desktop Head Unit 250 ms was enough and 100 ms wasn't. */
        const val FULL_LIST_DELAY_MS = 400L

        /** The reload comes within a few milliseconds of asking for it. */
        const val RELOAD_WAIT_MS = 150L
        private const val ROWS_ALWAYS_ON_SCREEN = 3
    }
}

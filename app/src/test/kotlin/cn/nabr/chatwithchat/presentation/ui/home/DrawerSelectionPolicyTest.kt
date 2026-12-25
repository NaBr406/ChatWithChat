package cn.nabr.chatwithchat.presentation.ui.home

import cn.nabr.chatwithchat.data.database.entity.ChatRoomV2
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawerSelectionPolicyTest {
    @Test
    fun resetDrawerSelection_clearsSelectionAndDialog_butPreservesSearchMode() {
        val state = HomeViewModel.ChatListState(
            chats = listOf(chatRoom(id = 1), chatRoom(id = 2)),
            isSelectionMode = true,
            isSearchMode = true,
            selectedChats = listOf(true, false),
            selectedCloudThreadIds = setOf("cloud-a"),
            showDeleteWarningDialog = true
        )

        val reset = resetDrawerSelectionState(state)

        assertFalse(reset.isSelectionMode)
        assertTrue(reset.selectedChats.none { it })
        assertFalse(reset.showDeleteWarningDialog)
        assertTrue(reset.selectedCloudThreadIds.isEmpty())
        assertTrue(reset.isSearchMode)
    }

    @Test
    fun drawerFullyClosed_afterAnyDismissPath_requestsSelectionReset() {
        listOf("scrim", "swipe", "back").forEach { dismissPath ->
            assertTrue(dismissPath, shouldResetSelectionAfterDrawerTransition(wasOpenOrOpening = true, isFullyClosed = true))
        }
    }

    @Test
    fun drawerStillClosing_doesNotResetSelectionEarly() {
        assertFalse(shouldResetSelectionAfterDrawerTransition(wasOpenOrOpening = true, isFullyClosed = false))
    }

    /** A debounced search reload used to reset the selection a long-press had just made. */
    @Test
    fun reloadingChats_keepsSelectionById() {
        val state = HomeViewModel.ChatListState(
            chats = listOf(chatRoom(id = 1), chatRoom(id = 2), chatRoom(id = 3)),
            isSelectionMode = true,
            selectedChats = listOf(false, true, false),
            selectedCloudThreadIds = setOf("cloud-a")
        )

        val reloaded = state.withChats(listOf(chatRoom(id = 3), chatRoom(id = 2)))

        assertEquals(listOf(false, true), reloaded.selectedChats)
        assertTrue(reloaded.isSelectionMode)
        assertEquals(setOf("cloud-a"), reloaded.selectedCloudThreadIds)
    }

    private fun chatRoom(id: Int) = ChatRoomV2(
        id = id,
        title = "Chat $id",
        enabledPlatform = emptyList()
    )

    @Test
    fun cloudHistorySectionsAndGroups_sortByUpdatedAtDescendingAndBucketByDate() {
        val zone = ZoneId.of("UTC")
        val today = LocalDate.of(2026, 12, 23)
        fun epoch(date: LocalDate, hour: Int): Long = date.atTime(hour, 0).atZone(zone).toEpochSecond()

        val entries = listOf(
            CloudHistoryEntry("older", "Older", archived = false, running = false, updatedAt = epoch(today.minusDays(14), 10)),
            CloudHistoryEntry("today-early", "Today Early", archived = false, running = false, updatedAt = epoch(today, 9)),
            CloudHistoryEntry("undated", "Undated", archived = false, running = false, updatedAt = null),
            CloudHistoryEntry("week", "Week", archived = false, running = false, updatedAt = epoch(today.minusDays(3), 12)),
            CloudHistoryEntry("today-late", "Today Late", archived = false, running = false, updatedAt = epoch(today, 18)),
            CloudHistoryEntry("yesterday", "Yesterday", archived = false, running = false, updatedAt = epoch(today.minusDays(1), 15)),
            CloudHistoryEntry("arch-old", "Archived Old", archived = true, running = false, updatedAt = epoch(today.minusDays(5), 8)),
            CloudHistoryEntry("arch-new", "Archived New", archived = true, running = false, updatedAt = epoch(today, 11))
        )

        val sections = entries.sections()
        assertEquals(
            listOf("today-late", "today-early", "yesterday", "week", "older", "undated"),
            sections.active.map { it.id }
        )
        assertEquals(
            listOf("arch-new", "arch-old"),
            sections.archived.map { it.id }
        )

        val groups = groupCloudHistoryByUpdatedAt(sections.active, today = today, zone = zone)
        assertEquals(
            listOf(
                ChatHistoryBucket.TODAY to listOf("today-late", "today-early"),
                ChatHistoryBucket.YESTERDAY to listOf("yesterday"),
                ChatHistoryBucket.PREVIOUS_7_DAYS to listOf("week"),
                ChatHistoryBucket.OLDER to listOf("older"),
                null to listOf("undated")
            ),
            groups.map { group -> group.bucket to group.entries.map { it.id } }
        )
    }
}

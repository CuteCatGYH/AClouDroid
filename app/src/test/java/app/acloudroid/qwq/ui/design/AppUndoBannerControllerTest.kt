package app.acloudroid.qwq.ui.design

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AppUndoBannerControllerTest {

    @Test
    fun `triggerUndo invokes onUndo and skips onCommit`() {
        val controller = AppUndoBannerController(CoroutineScope(SupervisorJob() + Dispatchers.Unconfined))
        var undone = 0
        var committed = 0

        controller.show(
            message = "Deleted 1 item",
            actionLabel = "Undo",
            durationMs = 60_000L,
            onUndo = { undone++ },
            onCommit = { committed++ }
        )
        val active = controller.current.value
        assertNotNull(active)

        controller.triggerUndo(active!!.id)
        assertNull(controller.current.value)
        assertEquals(1, undone)
        assertEquals(0, committed)
    }

    @Test
    fun `superseding banner commits previous pending delete immediately`() {
        val controller = AppUndoBannerController(CoroutineScope(SupervisorJob() + Dispatchers.Unconfined))
        val events = mutableListOf<String>()

        controller.show(
            message = "First",
            actionLabel = "Undo",
            durationMs = 60_000L,
            onUndo = { events += "undo1" },
            onCommit = { events += "commit1" }
        )
        controller.show(
            message = "Second",
            actionLabel = "Undo",
            durationMs = 60_000L,
            onUndo = { events += "undo2" },
            onCommit = { events += "commit2" }
        )

        assertEquals(listOf("commit1"), events)
        assertEquals("Second", controller.current.value?.message)

        controller.flushPending()
        assertEquals(listOf("commit1", "commit2"), events)
        assertNull(controller.current.value)
    }
}

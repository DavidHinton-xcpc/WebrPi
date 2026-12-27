package app.webrpi.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenWithTest {
    @Test fun `the file manager is always the first target`() {
        val targets = OpenWith.targets { emptyList() }
        assertEquals(listOf(OpenWith.Target.FileManager), targets)
    }

    @Test fun `apps follow the file manager in the resolver's order`() {
        // ResolveInfo is an Android class; the ordering decision only needs
        // the list's shape, so identity is enough here.
        val first = android.content.pm.ResolveInfo()
        val second = android.content.pm.ResolveInfo()
        val targets = OpenWith.targets { listOf(first, second) }
        assertEquals(3, targets.size)
        assertEquals(OpenWith.Target.FileManager, targets[0])
        assertTrue(targets[1] is OpenWith.Target.App)
        assertEquals(first, (targets[1] as OpenWith.Target.App).info)
        assertEquals(second, (targets[2] as OpenWith.Target.App).info)
    }
}

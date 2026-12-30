package app.webrpi.shell

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExternalBrowserTest {
    @Test
    fun `resolver's first handler becomes the targeted package`() {
        val first = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                packageName = "com.example.browser"
                name = "BrowserActivity"
            }
        }
        val second = ResolveInfo() // a search app ranked second must stay unused
        val intent = Intent(Intent.ACTION_VIEW) // data is irrelevant to the resolver decision
        assertEquals(
            "com.example.browser",
            ExternalBrowser.packageName(intent) { listOf(first, second) },
        )
    }

    @Test
    fun `no handler leaves the intent untargeted`() {
        val intent = Intent(Intent.ACTION_VIEW)
        assertNull(ExternalBrowser.packageName(intent) { emptyList() })
    }
}

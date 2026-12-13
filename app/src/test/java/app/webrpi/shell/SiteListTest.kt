package app.webrpi.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteListTest {
    private val cloud = "https://192.0.2.10"
    private val local = "https://192.0.2.10/local"
    private val lab = "https://lab.example.com:8443"

    // ---- seeding ------------------------------------------------------------

    @Test fun `an empty list takes the build's suggestions once`() {
        val (origins, seeded) = SiteList.seeded(emptyList(), false, listOf(cloud, local))
        assertEquals(listOf(cloud, local), origins)
        assertTrue(seeded)
    }

    @Test fun `a build without suggestions starts empty`() {
        val (origins, seeded) = SiteList.seeded(emptyList(), false, emptyList())
        assertTrue(origins.isEmpty())
        assertTrue(seeded)
    }

    @Test fun `suggestions are normalized, invalid ones dropped and duplicates merged`() {
        val (origins, _) = SiteList.seeded(emptyList(), false, listOf(" HTTPS://192.0.2.10:443/ ", cloud, "http://insecure.example", ""))
        assertEquals(listOf(cloud), origins)
    }

    @Test fun `an upgrade merges the sites that were pinned before`() {
        // A device upgrading keeps its saved sites and gains the pinned ones,
        // so the node it is connected to stays listed.
        val (origins, _) = SiteList.seeded(listOf(cloud), false, listOf(local))
        assertEquals(listOf(cloud, local), origins)
        assertEquals(local, SiteList.selected(local, origins))
    }

    @Test fun `suggestions never come back once they were added`() {
        val (first, seeded) = SiteList.seeded(emptyList(), false, listOf(cloud))
        // The user removed the suggestion; the seeded flag stays set.
        val (afterRemoval, _) = SiteList.afterRemoval(cloud, first)
        assertTrue(afterRemoval.isEmpty())
        val (again, _) = SiteList.seeded(afterRemoval, seeded, listOf(cloud))
        assertTrue("a removed suggestion must not reappear", again.isEmpty())
    }

    @Test fun `seeding respects the capacity limit`() {
        // A build may suggest more sites than the list holds. The list is
        // filled in the order given and the rest are left out.
        val many = (1..SavedOrigins.LIMIT + 5).map { "https://node-$it.example" }
        val (origins, _) = SiteList.seeded(emptyList(), false, many)
        assertEquals(SavedOrigins.LIMIT, origins.size)
        assertEquals(SavedOrigins.normalize(many.take(SavedOrigins.LIMIT)).toSet(), origins.toSet())
    }

    // ---- selection ----------------------------------------------------------

    @Test fun `the stored choice is used while it is still listed`() {
        assertEquals(local, SiteList.selected(local, listOf(cloud, local)))
    }

    @Test fun `without a choice the first site is selected`() {
        assertEquals(cloud, SiteList.selected(null, listOf(cloud, local)))
    }

    @Test fun `a choice that is no longer listed falls back to the first site`() {
        assertEquals(cloud, SiteList.selected(lab, listOf(cloud, local)))
    }

    @Test fun `no sites means no selection`() {
        assertNull(SiteList.selected(null, emptyList()))
        assertNull(SiteList.selected(cloud, emptyList()))
    }

    // ---- removal ------------------------------------------------------------

    @Test fun `any site can be removed, suggestions included`() {
        val (origins, _) = SiteList.seeded(emptyList(), false, listOf(cloud, local))
        val (remaining, _) = SiteList.afterRemoval(cloud, origins)
        assertEquals(listOf(local), remaining)
    }

    @Test fun `removing a site selects the one that takes its place`() {
        val origins = listOf(cloud, lab, local)
        val (remaining, next) = SiteList.afterRemoval(lab, origins)
        assertEquals(listOf(cloud, local), remaining)
        // Local moves up into the removed site's position.
        assertEquals(local, next)
    }

    @Test fun `removing the last of the list selects the one before it`() {
        val (remaining, next) = SiteList.afterRemoval(local, listOf(cloud, lab, local))
        assertEquals(listOf(cloud, lab), remaining)
        assertEquals(lab, next)
    }

    @Test fun `removing the last site leaves nothing selected`() {
        val (remaining, next) = SiteList.afterRemoval(local, listOf(local))
        assertTrue(remaining.isEmpty())
        assertNull(next)
    }

    @Test fun `removing an unlisted site changes nothing and selects the first`() {
        val (remaining, next) = SiteList.afterRemoval(lab, listOf(cloud, local))
        assertEquals(listOf(cloud, local), remaining)
        assertEquals(cloud, next)
    }
}

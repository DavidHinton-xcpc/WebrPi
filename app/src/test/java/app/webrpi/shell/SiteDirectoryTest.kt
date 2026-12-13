package app.webrpi.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteDirectoryTest {
    private val cloud = "https://192.0.2.10"
    private val local = "https://192.0.2.10/local"
    private val lab = "https://lab.example.com:8443"

    @Test fun `an unrenamed site shows its address`() {
        assertEquals("192.0.2.10/local", Site(local).label)
        assertEquals("192.0.2.10", Site(cloud).label)
    }

    @Test fun `a renamed site shows its name`() {
        assertEquals("家里的机器", Site(local, name = "家里的机器").label)
    }

    @Test fun `the scheme is never shown and the port is`() {
        assertEquals("192.0.2.10", Site("https://192.0.2.10:443").displayAddress)
        assertEquals("lab.example.com:8443", Site(lab).displayAddress)
        assertFalse(Site(lab).displayAddress.contains("https://"))
    }

    @Test fun `two sites on one host are told apart by their path`() {
        val sites = SiteDirectory.resolve(listOf(cloud, local), emptyMap())
        assertEquals(setOf("192.0.2.10", "192.0.2.10/local"), sites.map { it.displayAddress }.toSet())
        assertEquals(setOf(cloud, local), sites.map { it.origin }.toSet())
    }

    @Test fun `sites follow their label`() {
        val sites = SiteDirectory.resolve(listOf(local, lab), mapOf(local to "本机", lab to "实验室"))
        // Chinese labels sort after Latin ones, so the lab comes first.
        assertEquals(listOf(lab, local), sites.map { it.origin })
        assertEquals(listOf("实验室", "本机"), sites.map { it.label })
    }

    @Test fun `an unlabelled site sorts by its address, digits before letters`() {
        val sites = SiteDirectory.resolve(listOf(lab, local), emptyMap())
        assertEquals(listOf(local, lab), sites.map { it.origin })
    }

    @Test fun `a site listed twice appears once`() {
        assertEquals(listOf(cloud), SiteDirectory.resolve(listOf(cloud, cloud), emptyMap()).map { it.origin })
    }

    @Test fun `no sites means an empty list`() {
        assertTrue(SiteDirectory.resolve(emptyList(), emptyMap()).isEmpty())
    }

    @Test fun `labels of sites that are not listed are not shown`() {
        val sites = SiteDirectory.resolve(listOf(cloud, local), mapOf(local to "本机", lab to "gone"))
        assertEquals(listOf("192.0.2.10", "本机"), sites.map { it.label })
    }

    @Test fun `a label outlives the list and applies when the site returns`() {
        val names = SiteDirectory.renamed(emptyMap(), local, "本机")
        // The site is not listed now, so nothing shows the label…
        assertEquals(listOf(cloud), SiteDirectory.resolve(listOf(cloud), names).map { it.origin })
        // …but it was not forgotten.
        assertEquals("本机", SiteDirectory.resolve(listOf(cloud, local), names).last().label)
    }

    @Test fun `renaming replaces the previous label`() {
        val names = SiteDirectory.renamed(mapOf(local to "本机"), local, "工作站")
        assertEquals(mapOf(local to "工作站"), names)
    }

    @Test fun `a blank label removes it and falls back to the address`() {
        val names = SiteDirectory.renamed(mapOf(local to "本机"), local, "   ")
        assertNull(names[local])
        assertEquals("192.0.2.10/local", SiteDirectory.resolve(listOf(local), names).single().label)
    }

    @Test fun `labels are trimmed and may not exceed the limit`() {
        assertEquals("本机", SiteDirectory.cleanName("  本机  "))
        assertTrue(SiteDirectory.isValidName("a".repeat(SiteDirectory.NAME_LIMIT)))
        assertFalse(SiteDirectory.isValidName("a".repeat(SiteDirectory.NAME_LIMIT + 1)))
    }

    @Test fun `removing a site takes its label with it`() {
        val names = SiteDirectory.withoutNames(mapOf(local to "本机", lab to "实验室"), listOf(local))
        assertEquals(mapOf(local to "本机"), names)
    }
}

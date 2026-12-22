package app.webrpi.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StringsTest {
    @Test fun `both languages define exactly the same strings`() {
        assertEquals(Strings.keys("zh"), Strings.keys("en"))
    }

    @Test fun `nothing is left untranslated or blank`() {
        for (language in listOf("zh", "en")) {
            for (key in Strings.keys(language)) {
                val value = Strings[language, key]
                assertTrue("$language/$key is blank", value.isNotBlank())
            }
        }
    }

    @Test fun `placeholders survive translation`() {
        for (language in listOf("zh", "en")) {
            assertEquals(1, Regex("%s").findAll(Strings[language, "site_remove_text"]).count())
            assertEquals(1, Regex("%d").findAll(Strings[language, "error_load"]).count())
            // Elapsed text used by the background sheet.
            assertEquals(1, Regex("%d").findAll(Strings[language, "watch_minutes"]).count())
            // The background section has no accidental placeholders.
            for (key in listOf("background_battery_on", "background_battery_off", "background_startup_hint")) {
                assertEquals("$language/$key", 0, Regex("%[sd]").findAll(Strings[language, key]).count())
            }
            for (key in listOf("background_manage", "background_manage_waiting", "background_system", "watch_status", "watch_waiting")) {
                assertEquals("$language/$key", 0, Regex("%[sd]").findAll(Strings[language, key]).count())
            }
            for (key in listOf("background_manage_alive", "background_manage_stale")) {
                assertEquals("$language/$key", 1, Regex("%s").findAll(Strings[language, key]).count())
            }
            // The vendor guidance intentionally has no placeholder; the status
            // rows put the elapsed text into one.
            for (key in listOf("background_vendor", "background_harmony_title",
                "background_diagnostics")) {
                assertEquals(key, 0, Regex("%[sd]").findAll(Strings[language, key]).count())
            }
            for (key in listOf("background_watch_alive", "background_watch_stale", "background_fgs_type")) {
                assertEquals(key, 1, Regex("%s").findAll(Strings[language, key]).count())
            }
            assertEquals(1, Regex("%d").findAll(Strings[language, "background_watchdog"]).count())
            assertEquals(1, Regex("%s").findAll(Strings[language, "background_watchdog"]).count())
            assertEquals(0, Regex("%[sd]").findAll(Strings[language, "background_test_sent"]).count())
        }
    }

    @Test fun `any unknown language falls back to Chinese`() {
        assertEquals("zh", Strings.language(null))
        assertEquals("en", Strings.language("en"))
        assertEquals(Strings["zh", "refresh"], Strings["fr", "refresh"])
    }

    @Test fun `placeholders are filled with the matching kind of argument`() {
        assertEquals("页面加载失败（-6）", Strings.format("zh", "error_load", -6))
        assertEquals("line\nhint", Strings.format("en", "error_with_hint", "line", "hint"))
        assertEquals("移除站点？", Strings.format("zh", "site_remove_title"))
        for (language in listOf("zh", "en")) {
            val minutes = Strings.format(language, "watch_minutes", 7)
            assertTrue(language, Regex("7 ?(分钟|minutes)").containsMatchIn(minutes))
            assertTrue(language, !minutes.contains('%'))
        }
        for (language in listOf("zh", "en")) {
            val text = Strings.format(language, "site_remove_text", "Lab")
            assertTrue(text.contains("Lab"))
            assertTrue(!text.contains("%s"))
        }
    }

    @Test fun `a placeholder survives an argument of the wrong kind`() {
        assertEquals(Strings["en", "error_load"], Strings.format("en", "error_load", "six"))
    }
}

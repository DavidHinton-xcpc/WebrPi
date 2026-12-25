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
            // The background section has no accidental placeholders.
            for (key in listOf("background_battery_on", "background_battery_off", "background_startup_hint")) {
                assertEquals("$language/$key", 0, Regex("%[sd]").findAll(Strings[language, key]).count())
            }
            for (key in listOf("background_manage", "background_manage_hint", "background_system", "background_actions")) {
                assertEquals("$language/$key", 0, Regex("%[sd]").findAll(Strings[language, key]).count())
            }
            for (key in listOf("background_vendor", "background_harmony_title")) {
                assertEquals("$language/$key", 0, Regex("%[sd]").findAll(Strings[language, key]).count())
            }
            assertEquals(0, Regex("%[sd]").findAll(Strings[language, "background_test_sent"]).count())
            assertEquals(0, Regex("%[sd]").findAll(Strings[language, "mic_permission_explain"]).count())
            assertEquals(0, Regex("%[sd]").findAll(Strings[language, "mic_permission_denied"]).count())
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
            val text = Strings.format(language, "site_remove_text", "Lab")
            assertTrue(text.contains("Lab"))
            assertTrue(!text.contains("%s"))
        }
    }

    @Test fun `a placeholder survives an argument of the wrong kind`() {
        assertEquals(Strings["en", "error_load"], Strings.format("en", "error_load", "six"))
    }
}

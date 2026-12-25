package app.webrpi.shell

import app.webrpi.shell.MicrophonePermission.Action
import org.junit.Assert.*
import org.junit.Test

class MicrophonePermissionTest {
    private val audio = listOf(MicrophonePermission.RESOURCE_AUDIO_CAPTURE)
    private val camera = listOf("android.webkit.resource.VIDEO_CAPTURE")

    @Test fun `grants audio to the trusted site when runtime permission is already held`() {
        val action = MicrophonePermission.evaluate(
            "https://43.143.62.58",
            "https://43.143.62.58/?session=abc",
            "https://43.143.62.58",
            audio,
            hasRuntimeAudioPermission = true,
        )
        assertEquals(Action.GRANT_AUDIO, action)
    }

    @Test fun `asks for runtime permission when Android permission is not granted yet`() {
        val action = MicrophonePermission.evaluate(
            "https://43.143.62.58",
            "https://43.143.62.58/",
            "https://43.143.62.58",
            audio,
            hasRuntimeAudioPermission = false,
        )
        assertEquals(Action.REQUEST_RUNTIME_PERMISSION, action)
    }

    @Test fun `supports cloud-forwarded local prefix with pathless request origin`() {
        val action = MicrophonePermission.evaluate(
            "https://43.143.62.58/local",
            "https://43.143.62.58/local/?session=abc",
            "https://43.143.62.58",
            audio,
            hasRuntimeAudioPermission = true,
        )
        assertEquals(Action.GRANT_AUDIO, action)
        // Without /local the page does not belong to the /local site.
        assertEquals(
            Action.DENY,
            MicrophonePermission.evaluate("https://43.143.62.58/local", "https://43.143.62.58/", "https://43.143.62.58", audio, true),
        )
    }

    @Test fun `denies cross-origin requests untrusted sites and non-https origins`() {
        for (reqOrigin in listOf(
            "https://evil.example",
            "https://43.143.62.58:8443",
            "http://43.143.62.58",
            "null",
            "",
            null,
        )) {
            assertEquals(
                reqOrigin,
                Action.DENY,
                MicrophonePermission.evaluate("https://43.143.62.58", "https://43.143.62.58/", reqOrigin, audio, true),
            )
        }
        assertEquals(
            Action.DENY,
            MicrophonePermission.evaluate("https://other.example", "https://43.143.62.58/", "https://43.143.62.58", audio, true),
        )
        assertEquals(
            Action.DENY,
            MicrophonePermission.evaluate(null, "https://43.143.62.58/", "https://43.143.62.58", audio, true),
        )
        assertEquals(
            Action.DENY,
            MicrophonePermission.evaluate("https://43.143.62.58", null, "https://43.143.62.58", audio, true),
        )
    }

    @Test fun `denies camera or mixed resources and empty resource lists`() {
        for (resources in listOf(camera, emptyList(), audio + camera, listOf("android.webkit.resource.MIDI_SYSEX"))) {
            assertEquals(
                resources.toString(),
                Action.DENY,
                MicrophonePermission.evaluate("https://43.143.62.58", "https://43.143.62.58/", "https://43.143.62.58", resources, true),
            )
        }
    }
}

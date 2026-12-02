package moe.chensi.volume.audio

import moe.chensi.volume.audio.MixAllFocusPolicy.FocusLock
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Covers the focus-stack parsing that decides whether the mix-all policy may register.
 *
 * The samples are trimmed copies of real `dumpsys audio` output from a Pixel 11 Pro XL on
 * Android 17 (2026-12-02), including the leftover Telecom LOCK that left every app mute: a call
 * had ended while the policy was registered, so its abandon went to the policy and the entry was
 * never popped. Telling that leftover apart from a real call is the whole point of this parsing,
 * and it is the only part of the policy that can be checked without a device.
 */
class MixAllFocusPolicyTest {

    private val modeNormalNoOwner = """
        ## Audio mode:
          - Requested mode = MODE_NORMAL
          - Actual mode = MODE_NORMAL
          - Mode owner:
             None
    """.trimIndent()

    private val modeOwnedByTelecom = """
        ## Audio mode:
          - Requested mode = MODE_IN_COMMUNICATION
          - Actual mode = MODE_IN_COMMUNICATION
          - Mode owner:
             pack: com.android.server.telecom -- uid: 1000
    """.trimIndent()

    private val mediaEntry =
        "    source:android.os.BinderProxy@bd910ea -- pack: com.google.android.googlequicksearchbox" +
            " -- client: android.media.AudioManager@a48cb22 -- gain: GAIN" +
            " -- flags: DELAY_OK|PAUSES_ON_DUCKABLE_LOSS -- loss: LOSS_TRANSIENT -- uid: 10211"

    private val telecomLockEntry =
        "    source:android.os.Binder@d8fafdb -- pack: com.android.server.telecom" +
            " -- client: android.media.AudioManager@672dcaa -- gain: GAIN_TRANSIENT" +
            " -- flags: LOCK -- loss: none -- uid: 1000"

    private val ringEntry =
        "    source:android.os.Binder@aaaa -- pack: com.android.server.telecom" +
            " -- client: AudioFocus_For_Phone_Ring_And_Calls -- gain: GAIN_TRANSIENT" +
            " -- flags: DELAY_OK -- loss: none -- uid: 1000"

    private fun dump(vararg entries: String, mode: String = modeNormalNoOwner) = buildString {
        appendLine("> Audio Focus stack entries (last is top of stack):")
        entries.forEach { appendLine(it) }
        appendLine()
        appendLine(mode)
    }

    @Test
    fun `dumpsys without a focus stack block is not locked`() {
        assertEquals(FocusLock.None, MixAllFocusPolicy.parseFocusLock("", true))
        assertEquals(FocusLock.None, MixAllFocusPolicy.parseFocusLock(modeNormalNoOwner, true))
    }

    @Test
    fun `an empty focus stack is not locked`() {
        assertEquals(FocusLock.None, MixAllFocusPolicy.parseFocusLock(dump(), true))
    }

    @Test
    fun `a plain media owner on top is not locked`() {
        assertEquals(FocusLock.None, MixAllFocusPolicy.parseFocusLock(dump(mediaEntry), true))
    }

    @Test
    fun `a leftover LOCK with the mode back to normal is stale`() {
        val text = dump(mediaEntry, telecomLockEntry)
        assertEquals(FocusLock.Stale, MixAllFocusPolicy.parseFocusLock(text, true))
    }

    @Test
    fun `the same LOCK during a call is a real call`() {
        val text = dump(mediaEntry, telecomLockEntry, mode = modeOwnedByTelecom)
        assertEquals(FocusLock.Call, MixAllFocusPolicy.parseFocusLock(text, false))
    }

    @Test
    fun `a LOCK with the mode normal but an owner still named is a real call`() {
        // Mode owner lags a moment behind the mode itself, so a named owner wins over NORMAL.
        val text = dump(mediaEntry, telecomLockEntry, mode = modeOwnedByTelecom)
        assertEquals(FocusLock.Call, MixAllFocusPolicy.parseFocusLock(text, true))
    }

    @Test
    fun `only the top of the stack counts`() {
        // Last line is the top: a LOCK buried under a media owner no longer blocks anything.
        val text = dump(telecomLockEntry, mediaEntry)
        assertEquals(FocusLock.None, MixAllFocusPolicy.parseFocusLock(text, true))
    }

    @Test
    fun `the ring and call client id counts as locked without a LOCK flag`() {
        assertEquals(FocusLock.Stale, MixAllFocusPolicy.parseFocusLock(dump(ringEntry), true))
        assertEquals(FocusLock.Call, MixAllFocusPolicy.parseFocusLock(dump(ringEntry), false))
    }

    @Test
    fun `lines after the stack block are not read as entries`() {
        val text = buildString {
            appendLine("> Audio Focus stack entries (last is top of stack):")
            appendLine(mediaEntry)
            appendLine("  No external focus policy")
            appendLine(telecomLockEntry)
            appendLine(modeNormalNoOwner)
        }
        assertEquals(FocusLock.None, MixAllFocusPolicy.parseFocusLock(text, true))
    }
}

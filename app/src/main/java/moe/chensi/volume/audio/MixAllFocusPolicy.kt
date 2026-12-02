package moe.chensi.volume.audio

import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusInfo
import android.media.AudioManager
import android.media.audiopolicy.AudioPolicy
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import moe.chensi.volume.ToggleableBinderProxy
import org.joor.Reflect
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuRemoteProcess
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

/**
 * "Play everything at once": lets every app keep playing when another app starts, like the
 * volume mixer on a PC, so the per-app sliders are the only thing deciding what you hear.
 *
 * Why an external audio focus policy and not the TAKE_AUDIO_FOCUS appop (what ShizuTools'
 * MixedAudio does): denying that appop makes requestAudioFocus() return FAILED, and players
 * that follow the guidelines (ExoPlayer: Instagram, YouTube, Chrome) then refuse to play at
 * all. That was exactly Donald's bug. With a focus policy installed, MediaFocusControl skips its
 * own focus stack completely (requestAudioFocus returns WAITING_FOR_EXT_POLICY and hands the
 * request to us), so nobody gets a focus loss or a fade-out unless we send one. We answer
 * GRANTED to everyone, so every app believes it owns focus and keeps playing.
 *
 * Permissions (checked in AOSP AudioService, main branch):
 * - registerAudioPolicy() with a focus listener needs MODIFY_AUDIO_ROUTING. The shell uid has
 *   it, so this one call goes through Shizuku.
 * - setFocusRequestResultFromExtPolicy(), dispatchFocusChange() and unregisterAudioPolicy()
 *   only check that the caller owns the registered callback binder. They are called directly,
 *   so the policy keeps working when Shizuku stops later.
 * - AudioService links to our callback binder: when this process dies the policy is removed
 *   and Android falls back to normal focus handling. The phone can't get stuck in this mode.
 *
 * Exceptions, so alarms and calls are still heard:
 * - alarm: the other holders get a transient loss (they pause) and focus back afterwards;
 * - ringtone / call / VoIP: the others get a transient duck loss. Pausing during calls stays
 *   the job of CallMediaPauser, which knows about the "keep playing with headset" setting.
 *
 * Never register during a call. With a policy installed, abandonAudioFocus() goes to the policy
 * and no longer removes the caller from MediaFocusControl's own focus stack. Telecom puts a
 * LOCK entry on that stack for every call; if the call is still on when we register, its
 * abandon never clears the entry, canReassignAudioFocus() stays false and every later focus
 * request FAILS before it even reaches us (happened on 2026-12-02: registered at 10:15:55,
 * the call's abandon came at 10:15:57, and every app stayed mute until a reboot). So we only
 * register while the audio mode is NORMAL and the top of the focus stack (read from dumpsys
 * through Shizuku) isn't locked, and we read that stack once more right after registering: a call
 * can start inside that window, and backing out at once is what keeps its abandon on Android's own
 * path. A lock that is already stuck cannot be repaired from here (see [parseFocusLock]), so it
 * gets its own status and the user is told to restart instead of waiting for a call that ended.
 *
 * Risk: a requester waits at most 250 ms (AudioManager.EXT_FOCUS_POLICY_TIMEOUT_MS) for our
 * answer and gets FAILED after that. Our answer runs on its own thread and is a single direct
 * binder call, and this runs inside the accessibility service process, which Android doesn't
 * freeze. Not verified on a device yet.
 */
class MixAllFocusPolicy(private val context: Context, private val audioManager: AudioManager) {
    enum class Status { Off, Active, NeedsShizuku, WaitingForCallEnd, FocusStuck, Failed }

    private val _status = MutableStateFlow(Status.Off)
    val status: StateFlow<Status> = _status.asStateFlow()

    private val thread = HandlerThread("MixAllFocusPolicy").apply { start() }
    private val handler = Handler(thread.looper)

    // Everything below is only touched on [thread].
    private var wanted = false
    private var policy: AudioPolicy? = null
    /** Every client we granted focus to, by clientId, in request order. */
    private val holders = LinkedHashMap<String, AudioFocusInfo>()
    /** Alarm / call clients currently holding focus. */
    private val interrupters = mutableSetOf<String>()
    /** Clients we sent a transient loss to, which get AUDIOFOCUS_GAIN when the interrupters leave. */
    private val interrupted = mutableSetOf<String>()

    private val listener = object : AudioPolicy.AudioPolicyFocusListener() {
        override fun onAudioFocusRequest(afi: AudioFocusInfo, requestResult: Int) = onRequest(afi)
        override fun onAudioFocusAbandon(afi: AudioFocusInfo) = onAbandon(afi)
    }

    private val binderReceived = Shizuku.OnBinderReceivedListener { handler.post { if (wanted) register() } }

    /** Retries a postponed registration when a call ends (mode back to NORMAL). */
    private val modeListener = AudioManager.OnModeChangedListener { mode ->
        if (mode == AudioManager.MODE_NORMAL) scheduleRetry(CALL_END_SETTLE_MS)
    }

    private val retry = Runnable { if (wanted) register() }

    init {
        Shizuku.addBinderReceivedListenerSticky(binderReceived, handler)
        audioManager.addOnModeChangedListener({ handler.post(it) }, modeListener)
    }

    private fun scheduleRetry(delayMs: Long) {
        handler.removeCallbacks(retry)
        handler.postDelayed(retry, delayMs)
    }

    fun setEnabled(enabled: Boolean) {
        handler.post {
            Log.i(TAG, "setEnabled($enabled)")
            wanted = enabled
            if (enabled) register() else unregister()
        }
    }

    fun release() {
        Shizuku.removeBinderReceivedListener(binderReceived)
        runCatching { audioManager.removeOnModeChangedListener(modeListener) }
        handler.post {
            unregister()
            thread.quitSafely()
        }
    }

    private fun shizukuReady(): Boolean = try {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    private fun register() {
        if (policy != null) return
        if (!shizukuReady()) {
            Log.i(TAG, "Shizuku not ready yet, registering once its binder arrives")
            _status.value = Status.NeedsShizuku
            return
        }
        val lockBefore =
            if (audioManager.mode != AudioManager.MODE_NORMAL) FocusLock.Call else focusLockState()
        if (lockBefore != FocusLock.None) {
            if (lockBefore == FocusLock.Stale) {
                // Only a reboot, or a call that ends with no policy registered, pops that entry.
                Log.w(TAG, "A leftover call LOCK is stuck on the focus stack; a reboot is needed")
                _status.value = Status.FocusStuck
            } else {
                Log.i(TAG, "Call or locked focus (mode ${audioManager.mode}), registering later")
                _status.value = Status.WaitingForCallEnd
            }
            // The mode listener covers calls ending; the timer covers a lock left behind otherwise
            scheduleRetry(LOCKED_RETRY_MS)
            return
        }
        handler.removeCallbacks(retry)

        val p = try {
            AudioPolicy.Builder(shellContext())
                .setLooper(thread.looper)
                .also { it.setAudioPolicyFocusListener(listener) }
                .setIsAudioFocusPolicy(true)
                .build()
        } catch (t: Throwable) {
            Log.e(TAG, "Building the focus policy failed", t)
            _status.value = Status.Failed
            return
        }

        // Manager wrapped AudioManager's IAudioService binder; inside withEnabled the
        // transaction goes through Shizuku, so AudioService sees the shell uid.
        val result = try {
            ToggleableBinderProxy.withEnabled { registerMethod.invoke(audioManager, p) as Int }
        } catch (t: Throwable) {
            Log.e(TAG, "registerAudioPolicy threw", unwrap(t))
            _status.value = Status.Failed
            return
        }

        if (result != AUDIO_MANAGER_SUCCESS) {
            // AudioService logs the exact reason ("Permission denied to register audio policy...")
            Log.w(TAG, "registerAudioPolicy returned $result")
            _status.value = Status.Failed
            return
        }

        policy = p
        _status.value = Status.Active
        Log.i(TAG, "Focus policy active: every app may play at the same time")

        // A call can start between the check above and registerAudioPolicy. Its LOCK is then
        // already on MediaFocusControl's stack while the abandon would come to us, which is the
        // exact combination that leaves the lock there for good and mutes every app. Backing out
        // keeps that abandon on Android's own path. Unknown is deliberately left alone: the check
        // before registering already refuses that case, and treating an unreadable dumpsys as a
        // lock here would register and unregister in a loop.
        val lockAfter = focusLockState()
        if (lockAfter == FocusLock.Call || lockAfter == FocusLock.Stale) {
            Log.w(TAG, "A call started while registering; backing out so its lock can clear")
            unregister()
            _status.value = Status.WaitingForCallEnd
            scheduleRetry(CALL_END_SETTLE_MS)
        }
    }

    /**
     * AudioService rebuilds the AttributionSource from the parcel and throws "Calling uid: 2000
     * doesn't match source uid: <ours>" when it isn't the binder caller. The call arrives from
     * Shizuku's server process, so the policy has to carry Shizuku's uid instead of ours
     * (seen on the Pixel 11 Pro XL, Android 17, 2026-12-02). AudioPolicy reads it from
     * context.getAttributionSource(), so a wrapper that answers with the shell identity is enough.
     */
    private fun shellContext(): Context {
        val uid = Shizuku.getUid()
        val source = AttributionSource.Builder(uid)
            .apply { if (uid == SHELL_UID) setPackageName(SHELL_PACKAGE) }
            .build()
        return object : ContextWrapper(context) {
            override fun getAttributionSource(): AttributionSource = source
        }
    }

    /** What the top of MediaFocusControl's own focus stack says about calls. */
    internal enum class FocusLock { None, Call, Stale, Unknown }

    /**
     * Runs `dumpsys audio` through Shizuku and classifies the top of the focus stack. There is no
     * API for that stack, hence the dumpsys route. Unknown on failure, which the caller treats as
     * "a call holds it": registering on top of a call lock breaks focus for every app, while
     * waiting only delays this feature.
     */
    private fun focusLockState(): FocusLock = try {
        val process = Reflect.onClass(Shizuku::class.java)
            .call("newProcess", arrayOf("dumpsys", "audio"), null, null)
            .get<ShizukuRemoteProcess>()
        val text = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor()
        parseFocusLock(text, audioManager.mode == AudioManager.MODE_NORMAL)
    } catch (t: Throwable) {
        Log.w(TAG, "Couldn't read the focus stack, assuming a call holds it", t)
        FocusLock.Unknown
    }

    private fun unregister() {
        handler.removeCallbacks(retry)
        val p = policy ?: run {
            if (!wanted) _status.value = Status.Off
            return
        }
        // Give paused apps their focus back before we go, otherwise they wait for a gain forever.
        restoreInterrupted(p)
        policy = null
        holders.clear()
        interrupters.clear()
        try {
            unregisterMethod.invoke(audioManager, p)
        } catch (t: Throwable) {
            Log.w(TAG, "unregisterAudioPolicy threw", unwrap(t))
        }
        _status.value = Status.Off
        Log.i(TAG, "Focus policy removed, normal Android focus handling again")
    }

    private fun onRequest(afi: AudioFocusInfo) {
        val p = policy ?: return
        val id = afi.clientId
        holders.remove(id)
        holders[id] = afi

        // Answer first: the requesting app is blocked waiting for this (250 ms max).
        if (!call(setResultMethod, afi, AudioManager.AUDIOFOCUS_REQUEST_GRANTED, p)) return
        Log.i(TAG, "Granted ${afi.packageName} (gain ${afi.gainRequest}, holders ${holders.size})")

        val loss = interruptionFor(afi)
        if (loss != null) {
            interrupters += id
            interrupted -= id
            for ((otherId, other) in holders) {
                if (otherId == id || otherId in interrupters) continue
                if (call(dispatchMethod, other, loss, p)) interrupted += otherId
            }
        } else if (interrupters.remove(id)) {
            // Same client now asks for plain media focus (e.g. a VoIP app ending its call)
            if (interrupters.isEmpty()) restoreInterrupted(p)
        }
    }

    private fun onAbandon(afi: AudioFocusInfo) {
        val p = policy ?: return
        val id = afi.clientId
        Log.i(TAG, "Abandoned by ${afi.packageName}")
        holders.remove(id)
        interrupted -= id
        if (interrupters.remove(id) && interrupters.isEmpty()) restoreInterrupted(p)
    }

    private fun restoreInterrupted(p: AudioPolicy) {
        for (id in interrupted) {
            holders[id]?.let { call(dispatchMethod, it, AudioManager.AUDIOFOCUS_GAIN, p) }
        }
        interrupted.clear()
    }

    private fun interruptionFor(afi: AudioFocusInfo): Int? {
        val usage = runCatching { afi.attributes.usage }.getOrNull()
        return when {
            usage == AudioAttributes.USAGE_ALARM -> AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
            afi.clientId == CALL_CLIENT_ID ||
                usage == AudioAttributes.USAGE_NOTIFICATION_RINGTONE ||
                usage == AudioAttributes.USAGE_VOICE_COMMUNICATION ->
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK

            else -> null
        }
    }

    /**
     * Calls one of the focus policy methods. If AudioService says the policy is unknown
     * ("Unregistered AudioPolicy ..."), it was dropped on the system side: forget it, so we
     * register again next time instead of failing every request.
     */
    private fun call(method: Method, vararg args: Any): Boolean = try {
        method.invoke(audioManager, *args)
        true
    } catch (t: Throwable) {
        val cause = unwrap(t)
        Log.w(TAG, "${method.name} failed", cause)
        if (cause is IllegalStateException) {
            policy = null
            holders.clear()
            interrupters.clear()
            interrupted.clear()
            _status.value = Status.Failed
            if (wanted) handler.post { register() }
        }
        false
    }

    private fun unwrap(t: Throwable): Throwable =
        if (t is InvocationTargetException) t.targetException ?: t else t

    companion object {
        private const val TAG = "MixAllFocusPolicy"

        private const val CALL_END_SETTLE_MS = 3_000L
        private const val LOCKED_RETRY_MS = 60_000L
        private val FLAGS = Regex("flags: (\\S+)")

        /** `dumpsys audio` prints this when no app owns the audio mode, so no call is going on. */
        private val MODE_OWNER_NONE = Regex("""Mode owner:\s*None""")

        /**
         * Pure half of [focusLockState], split off so it can be unit-tested against real
         * `dumpsys audio` output. The last `source:` line of the "Audio Focus stack entries"
         * block is the top of the stack.
         *
         * A LOCK on top does not have to mean a call is going on: a call that ended while a focus
         * policy was registered leaves its entry behind for good, because Telecom's abandon went
         * to the policy instead of to MediaFocusControl. Such a leftover is told apart from a real
         * call by the audio mode, which is NORMAL with no mode owner once the call is over.
         *
         * Checked against AOSP master: requestAudioFocus() calls canReassignAudioFocus() before it
         * hands anything to an external policy, so while that LOCK is on top every request without
         * AUDIOFOCUS_FLAG_DELAY_OK returns FAILED and never reaches us. Registering anyway was the
         * first idea and does not help; only a reboot clears it.
         */
        internal fun parseFocusLock(dumpsysAudio: String, modeIsNormal: Boolean): FocusLock {
            val top = dumpsysAudio.substringAfter("Audio Focus stack entries", "")
                .lineSequence().drop(1).map { it.trim() }
                .takeWhile { it.startsWith("source:") }
                .lastOrNull() ?: return FocusLock.None
            val flags = FLAGS.find(top)?.groupValues?.get(1).orEmpty()
            val locked = "LOCK" in flags.split('|') || CALL_CLIENT_ID in top
            return when {
                !locked -> FocusLock.None
                !modeIsNormal -> FocusLock.Call
                MODE_OWNER_NONE.containsMatchIn(dumpsysAudio) -> FocusLock.Stale
                else -> FocusLock.Call
            }
        }

        private const val SHELL_UID = 2000 // Process.SHELL_UID is @SystemApi
        private const val SHELL_PACKAGE = "com.android.shell"

        /** AudioManager.SUCCESS, which is @hide. */
        private const val AUDIO_MANAGER_SUCCESS = 0

        /** AudioSystem.IN_VOICE_COMM_FOCUS_ID, used by Telecom for ringing and calls. */
        private const val CALL_CLIENT_ID = "AudioFocus_For_Phone_Ring_And_Calls"

        // @SystemApi methods aren't in the public AudioManager, so they're looked up once.
        // Hidden API checks are lifted for the whole app in MyApplication.
        private val registerMethod: Method by lazy {
            AudioManager::class.java.getMethod("registerAudioPolicy", AudioPolicy::class.java)
        }
        private val unregisterMethod: Method by lazy {
            AudioManager::class.java.getMethod("unregisterAudioPolicy", AudioPolicy::class.java)
        }
        private val setResultMethod: Method by lazy {
            AudioManager::class.java.getMethod(
                "setFocusRequestResult",
                AudioFocusInfo::class.java, Int::class.javaPrimitiveType, AudioPolicy::class.java
            )
        }
        private val dispatchMethod: Method by lazy {
            AudioManager::class.java.getMethod(
                "dispatchAudioFocusChange",
                AudioFocusInfo::class.java, Int::class.javaPrimitiveType, AudioPolicy::class.java
            )
        }
    }
}

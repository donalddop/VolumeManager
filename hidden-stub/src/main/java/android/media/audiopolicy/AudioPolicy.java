package android.media.audiopolicy;

import android.content.Context;
import android.media.AudioFocusInfo;
import android.os.Looper;

/** Stub of the @SystemApi class, see frameworks/base/media/java/android/media/audiopolicy/AudioPolicy.java */
public class AudioPolicy {
    private AudioPolicy() { throw new RuntimeException("Stub!"); }

    public static class Builder {
        public Builder(Context context) { throw new RuntimeException("Stub!"); }

        public Builder setLooper(Looper looper) throws IllegalArgumentException {
            throw new RuntimeException("Stub!");
        }

        // Returns void in AOSP, unlike the other setters.
        public void setAudioPolicyFocusListener(AudioPolicyFocusListener l) {
            throw new RuntimeException("Stub!");
        }

        public Builder setIsAudioFocusPolicy(boolean isFocusPolicy) {
            throw new RuntimeException("Stub!");
        }

        public AudioPolicy build() { throw new RuntimeException("Stub!"); }
    }

    public static abstract class AudioPolicyFocusListener {
        public void onAudioFocusGrant(AudioFocusInfo afi, int requestResult) {}
        public void onAudioFocusLoss(AudioFocusInfo afi, boolean wasNotified) {}
        public void onAudioFocusRequest(AudioFocusInfo afi, int requestResult) {}
        public void onAudioFocusAbandon(AudioFocusInfo afi) {}
    }
}

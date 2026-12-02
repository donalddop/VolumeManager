package android.media;

import android.os.Parcel;
import android.os.Parcelable;

/** Stub of the @SystemApi class, see frameworks/base/media/java/android/media/AudioFocusInfo.java */
public final class AudioFocusInfo implements Parcelable {
    public AudioAttributes getAttributes() { throw new RuntimeException("Stub!"); }
    public int getClientUid() { throw new RuntimeException("Stub!"); }
    public String getClientId() { throw new RuntimeException("Stub!"); }
    public String getPackageName() { throw new RuntimeException("Stub!"); }
    public int getGainRequest() { throw new RuntimeException("Stub!"); }
    public int getLossReceived() { throw new RuntimeException("Stub!"); }
    public int getFlags() { throw new RuntimeException("Stub!"); }

    @Override
    public int describeContents() { throw new RuntimeException("Stub!"); }

    @Override
    public void writeToParcel(Parcel dest, int flags) { throw new RuntimeException("Stub!"); }
}

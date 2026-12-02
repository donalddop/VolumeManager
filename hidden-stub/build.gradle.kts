// Compile-only stubs for @SystemApi framework classes that are missing from the public
// android.jar. The app depends on this module with compileOnly, so none of these classes end
// up in the APK: at runtime the real framework classes from the boot classpath are used.
// Every signature here must match AOSP exactly (including return types), otherwise the call
// fails at runtime with NoSuchMethodError.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "moe.chensi.hiddenstub"
    compileSdk = 36

    defaultConfig {
        minSdk = 33
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

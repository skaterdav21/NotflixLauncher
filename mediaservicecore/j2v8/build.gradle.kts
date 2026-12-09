plugins { id("com.android.library") }

android {
    namespace = "com.eclipsesource.v8"
    compileSdk = 36
    // The NDK the app uses: without one here the build could not strip libj2v8.so and shipped it with its
    // debug info (about 12 MB more per ABI). Same V8, just without the symbols.
    ndkVersion = "29.0.14206865"
    defaultConfig { minSdk = 24 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
}

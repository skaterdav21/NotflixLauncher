plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    // Sources: SmartTube's, pinned, with ours on top (root build.gradle.kts, prepareEngineSources).
    sourceSets["main"].java.srcDir(rootProject.layout.buildDirectory.dir("engine/youtubeapi"))
    namespace = "com.liskovsoft.youtubeapi"
    compileSdk = 36
    defaultConfig { minSdk = 24 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
}

dependencies {
    // javax.annotation.Nonnull and Nullable, which some engine files use.
    compileOnly("com.google.code.findbugs:jsr305:3.0.2")

    implementation(project(":mediaservicecore:sharedutils"))
    api(project(":mediaservicecore:mediaserviceinterfaces"))
    implementation(project(":mediaservicecore:j2v8"))

    implementation("com.squareup.retrofit2:retrofit:2.9.0")
    implementation("com.squareup.retrofit2:converter-gson:2.9.0")
    implementation("com.google.code.gson:gson:2.10.1")
    implementation("com.jayway.jsonpath:json-path:2.4.0")

    implementation("io.reactivex.rxjava2:rxandroid:2.1.1")
    implementation("io.reactivex.rxjava2:rxjava:2.2.21")
    implementation("androidx.annotation:annotation:1.9.1")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.github.florianingerl.util:regex:1.1.11")
    implementation("androidx.webkit:webkit:1.11.0")
    compileOnly("com.grack:nanojson:1.7") // runtime copy comes from NewPipe extractor in :app
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_1_8) } }

tasks.named("preBuild") { dependsOn(":prepareEngineSources") }

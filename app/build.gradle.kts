plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.kapt")
}
val ggufProbe = providers.gradleProperty("ideamapGgufProbe").orNull == "true"
android {
    namespace = "com.hinz.ideamap"
    System.getenv("IDEAMAP_DEBUG_KEYSTORE")?.let {
        signingConfigs.getByName("debug").storeFile = file(it)
    }
    if (ggufProbe) ndkVersion = "27.2.12479018"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.hinz.ideamap"
        minSdk = 29
        ndk { abiFilters += "arm64-v8a" }
        targetSdk = 36
        versionCode = 59
        versionName = if (ggufProbe) "0.11.6-privacy" else "0.11.6"
        buildConfigField("boolean", "GGUF_PROBE", ggufProbe.toString())
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        javaCompileOptions { annotationProcessorOptions { arguments["room.schemaLocation"] = "$projectDir/schemas" } }
    }
    buildFeatures { compose = true; buildConfig = true }
    if (ggufProbe) {
        externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }
        defaultConfig { externalNativeBuild { cmake { arguments += "-DANDROID_STL=c++_static"; targets += "ideamap_gguf" } } }
        packaging { jniLibs.excludes += "**/libOpenCL.so" }
    }
    androidResources { ignoreAssetsPattern = "!.svn:!.git:!whisper-base" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
// Use the installed JDK to compile Java 17 bytecode without downloading another JDK.
kotlin { jvmToolchain(21); compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    implementation("androidx.work:work-runtime-ktx:2.11.1")
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.18.1")
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.json:json:20240303")
    implementation(files("libs/sherpa-onnx-2.0.0.aar"))
    implementation(platform("androidx.compose:compose-bom:2025.12.00"))
    implementation("androidx.activity:activity-compose:1.12.2")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    kapt("androidx.room:room-compiler:2.8.5")
    // LiteRT-LM uses Kotlin 2.4 metadata; Room must read that newer stdlib metadata.
    kapt("org.jetbrains.kotlin:kotlin-metadata-jvm:2.4.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.room:room-testing:2.8.5")
}

tasks.register("checkSttInputs") {
    doLast {
        listOf("libs/sherpa-onnx-2.0.0.aar").forEach {
            check(file(it).isFile) { "Missing offline STT dependency: $it. Run python tools/fetch_stt.py from the project root." }
        }
    }
}
tasks.named("preBuild") { dependsOn("checkSttInputs") }

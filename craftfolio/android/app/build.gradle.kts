plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}
val craftfolioAbi = providers.gradleProperty("craftfolio.abi").getOrElse("arm64-v8a")
android {
    namespace = "io.github.sid1524.craftfolio"
    compileSdk = 37
    ndkVersion = "29.0.14206865"
    defaultConfig {
        applicationId = "io.github.sid1524.craftfolio"
        minSdk = 29
        targetSdk = 36
        versionCode = 2
        versionName = "0.1.0-dev.2"
        ndk { abiFilters.add(craftfolioAbi) }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    packaging {
        // Smaller sideload APKs; Android extracts native libraries at install time.
        jniLibs.useLegacyPackaging = true
        dex.useLegacyPackaging = true
        jniLibs.pickFirsts.add("**/libjnidispatch.so")
    }
}
dependencies {
    implementation(project(":design"))
    implementation(project(":pdf"))
    implementation(project(":grid"))
    implementation(project(":word"))
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
}

// Build the native presentation renderer with optimizations even in the Android debug APK.
// Generate matching Kotlin bindings for the resulting bridge.
val deckDir = rootDir.parentFile.resolve("deck-bridge")
val cargo = System.getenv("CARGO") ?: run {
    val exe = if (System.getProperty("os.name").lowercase().startsWith("windows")) "cargo.exe" else "cargo"
    val rustup = File(System.getProperty("user.home"), ".cargo/bin/$exe")
    if (rustup.isFile) rustup.absolutePath else exe
}
val deckJni = layout.buildDirectory.dir("generated/deck/jniLibs")
val deckKotlin = layout.buildDirectory.dir("generated/deck/kotlin")
val buildDeck by tasks.registering(Exec::class) {
    workingDir(deckDir)
    environment("ANDROID_NDK_HOME", androidComponents.sdkComponents.ndkDirectory.get().asFile.absolutePath)
    // Do not let a newer library from an earlier build profile mask this build's output.
    doFirst { delete(deckJni.get().file("$craftfolioAbi/libcraftfolio_deck_bridge.so").asFile) }
    commandLine(cargo, "ndk", "-t", craftfolioAbi, "--platform", "29", "-o", deckJni.get().asFile.absolutePath, "build", "--release", "--locked")
    outputs.dir(deckJni)
    outputs.upToDateWhen { false }
}
val bindDeck by tasks.registering(Exec::class) {
    dependsOn(buildDeck)
    workingDir(deckDir)
    commandLine(cargo, "run", "--locked", "--features", "bindgen", "--bin", "craftfolio-deck-bindgen", "--", "generate", deckJni.get().file("$craftfolioAbi/libcraftfolio_deck_bridge.so").asFile.absolutePath, "--language", "kotlin", "--out-dir", deckKotlin.get().asFile.absolutePath, "--no-format")
    inputs.file(deckJni.map { it.file("$craftfolioAbi/libcraftfolio_deck_bridge.so") })
    outputs.dir(deckKotlin)
}
androidComponents.onVariants { variant ->
    variant.sources.java?.addStaticSourceDirectory(deckKotlin.get().asFile.absolutePath)
    variant.sources.jniLibs?.addStaticSourceDirectory(deckJni.get().asFile.absolutePath)
}
tasks.named("preBuild") { dependsOn(bindDeck) }
dependencies {
    implementation(libs.jna) { artifact { type = "aar" } }
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)
}

dependencies { testImplementation(libs.junit) }

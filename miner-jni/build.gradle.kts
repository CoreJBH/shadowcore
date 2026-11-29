plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.corejbh.shadowcore.miner.jni"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    // The real engine is a prebuilt libxmrig.so linked by the owner of this
    // module (see src/main/cpp/CMakeLists.txt and include/shadowcore_miner.h).
    // Nothing is compiled here until that binary exists, so no fake ELF is
    // packaged: ShadowMiner falls back to the simulation adapter instead.
    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
    }
}

dependencies {
    api(project(":core:model"))
    api(project(":core:common"))

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

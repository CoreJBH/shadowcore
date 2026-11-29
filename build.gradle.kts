plugins {
    // AGP 8.11 is the first plugin line that builds against API 36 without
    // warnings; it pairs with Gradle 8.13 and Kotlin 2.0.21.
    id("com.android.application") version "8.11.1" apply false
    id("com.android.library") version "8.11.1" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.jvm") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
}

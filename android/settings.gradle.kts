pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    // Downloads the JDK toolchain (17) automatically if it is not installed.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "WaterBuddy"

include(":app")

// Core: shared, no UI features
include(":core:model")    // plain data types (DrinkLog, Mood, Settings...)
include(":core:mood")     // pure Kotlin mood + reminder-spacing logic (JVM, unit-testable)
include(":core:data")     // Room DB, DataStore, repositories, sync engine
include(":core:network")  // Retrofit client, Firebase auth token handling
include(":core:designsystem") // theme, fonts, shared components, placeholder pond scene

// Features: each can be tested and shipped independently
include(":feature:today")   // pond screen, log drink, progress ring
include(":feature:pet")     // Rive player, collection/shop
include(":feature:remind")  // schedule engine, notification builder, actions
include(":feature:overlay") // foreground service + edge-peek window
include(":feature:social")  // friends, nudges, shared pond
include(":feature:billing") // Play Billing wrapper, paywall
include(":feature:ads")     // AdMob ads and consent, set from the admin panel

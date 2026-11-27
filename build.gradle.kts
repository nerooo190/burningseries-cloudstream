buildscript {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
    dependencies {
        classpath("com.android.tools.build:gradle:8.7.3")
        // AGP 8.7 bundles a D8 version that predates Kotlin 2.4 metadata.
        classpath("com.android.tools:r8:9.1.39")
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.0")
        classpath("com.github.recloudstream.gradle:gradle:69fdb8f")
    }
}

allprojects {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}

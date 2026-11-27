import com.android.build.gradle.LibraryExtension
import com.lagradost.cloudstream3.gradle.CloudstreamExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

apply(plugin = "com.android.library")
apply(plugin = "org.jetbrains.kotlin.android")
apply(plugin = "com.lagradost.cloudstream3.gradle")

version = 4

configure<LibraryExtension> {
    namespace = "dev.burningseries.cloudstream"
    compileSdk = 35
    buildToolsVersion = "35.0.0"
    defaultConfig.minSdk = 21

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

tasks.withType<KotlinJvmCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_11)
    }
}

configure<CloudstreamExtension> {
    providers.environmentVariable("GITHUB_REPOSITORY").orNull?.let { setRepo(it) }
    description = "Serienkatalog, Episoden und verfügbare Streams von Burning Series"
    authors = listOf("BurningSeries-Cloudstream")
    language = "de"
    tvTypes = listOf("TvSeries")
    status = 3
}

dependencies {
    add("cloudstream", "com.lagradost:cloudstream3:pre-release")
    add("compileOnly", "com.github.Blatzar:NiceHttp:0.4.18")
    add("compileOnly", "androidx.fragment:fragment:1.8.9")
    add("compileOnly", "org.jsoup:jsoup:1.22.1")
    add("compileOnly", "org.jspecify:jspecify:1.0.0")
    add("compileOnly", "org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    add("testImplementation", "junit:junit:4.13.2")
    add("testImplementation", "org.jsoup:jsoup:1.22.1")
    add("testImplementation", "org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
}

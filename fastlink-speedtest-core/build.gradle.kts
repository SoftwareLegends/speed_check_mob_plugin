import java.time.Duration

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    `maven-publish`
}

android {
    namespace = "com.speedtest.sdk.core"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions { jvmTarget = "17" }

    testOptions {
        unitTests.all {
            // Timing-based tests (real sockets, sleeps) dominate wall time; run test classes in parallel forks.
            it.maxParallelForks = 4
            it.maxHeapSize = "768m"
            it.timeout.set(Duration.ofMinutes(8))
            it.testLogging { events("started", "passed", "failed"); showStandardStreams = false }
        }
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
            // Javadoc jar omitted intentionally — JitPack does not require it,
            // and Dokka can fail on some Kotlin/Compose constructs.
            // Re-add `withJavadocJar()` only when publishing to Maven Central.
        }
    }
}

// Library code is identical in debug and release; running the same unit tests twice only doubles the wall time.
androidComponents {
    beforeVariants(selector().withBuildType("release")) { variant ->
        variant.enableUnitTest = false
    }
}

dependencies {
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp.core)
    implementation(libs.okhttp.logging)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.okhttp.mockwebserver)
}

// ----- Fastlink SpeedTest publishing -----
afterEvaluate {
    publishing {
        publications {
            create<MavenPublication>("release") {
                from(components["release"])

                groupId    = providers.gradleProperty("FASTLINK_GROUP").get()
                artifactId = "fastlink-speedtest-core"
                // On JitPack the git tag is the version (JITPACK=true, VERSION=<tag>); locally FASTLINK_VERSION.
                version    = if (providers.environmentVariable("JITPACK").orNull == "true") {
                    providers.environmentVariable("VERSION").get()
                } else {
                    providers.gradleProperty("FASTLINK_VERSION").get()
                }

                pom {
                    name.set("Fastlink SpeedTest Core")
                    description.set("Fastlink SpeedTest — headless speed-test engine for Android.")
                    url.set(providers.gradleProperty("FASTLINK_URL").get())
                    licenses {
                        license {
                            name.set(providers.gradleProperty("FASTLINK_LICENSE_NAME").get())
                            url.set(providers.gradleProperty("FASTLINK_LICENSE_URL").get())
                        }
                    }
                    developers {
                        developer {
                            id.set(providers.gradleProperty("FASTLINK_DEV_ID").get())
                            name.set(providers.gradleProperty("FASTLINK_DEV_NAME").get())
                        }
                    }
                    scm {
                        url.set(providers.gradleProperty("FASTLINK_URL").get())
                        connection.set(providers.gradleProperty("FASTLINK_SCM").get())
                        developerConnection.set(providers.gradleProperty("FASTLINK_SCM").get())
                    }
                }
            }
        }
    }
}

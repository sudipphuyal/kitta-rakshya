plugins { id("org.jetbrains.kotlin.jvm") }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
dependencies { testImplementation(kotlin("test-junit")) }
tasks.test {
    maxParallelForks = 4
    // Optional folder holding provider snapshots; tests against real data skip themselves without it.
    // Declared as an input because Gradle otherwise reuses old results when this setting changes.
    inputs.property("providers", System.getenv("KR_PROVIDERS") ?: "")
    System.getenv("KR_PROVIDERS")?.let { environment("KR_PROVIDERS", it) }
    testLogging { events("failed", "skipped"); showStandardStreams = true; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

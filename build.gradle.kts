plugins {
    id("com.android.application") version "9.5.3"
}

// AGP rejects the package attribute that Soong needs, so Gradle gets a copy without it.
val gradleManifest = layout.buildDirectory.file("gradle-manifest/AndroidManifest.xml").get().asFile
gradleManifest.parentFile.mkdirs()
gradleManifest.writeText(
    file("AndroidManifest.xml").readText().replace(Regex("""\s+package="[^"]*""""), "")
)

android {
    namespace = "com.asiks.carsound"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.asiks.carsound"
        minSdk = 34
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
    }

    sourceSets {
        getByName("main") {
            manifest.srcFile(gradleManifest)
            java.directories.add("src")
            res.directories.add("res")
        }
        getByName("debug") {
            manifest.srcFile("gradle-debug/AndroidManifest.xml")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = false
    }
}

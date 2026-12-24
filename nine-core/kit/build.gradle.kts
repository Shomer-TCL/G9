plugins {
    id("com.android.library")
}

// What TG9's "send photo or video" gallery and the G9 gallery app share: reading photos and
// videos through MediaStore, the newest-first rows with day headers, thumbnails, marks, and the
// zoomable picture. Built on :core like the apps themselves. Every app that includes it names the
// two modules :core and :kit.
android {
    namespace = "dev.g9.kit"
    compileSdk = 36

    defaultConfig {
        minSdk = 29
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }


    lint {
        disable += "SetTextI18n"
        // HAS_TRASH would need the androidx annotation library for one hint to lint.
        disable += "AnnotateVersionCheck"
        // compileSdk is raised on purpose, not whenever a newer platform appears.
        disable += "GradleDependency"
        warningsAsErrors = true
        abortOnError = true
    }
}

dependencies {
    implementation(project(":core"))
    testImplementation("junit:junit:4.13.2")
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

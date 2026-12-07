import java.util.Properties

plugins {
    id("com.android.application") version "9.0.1"
}

val demoCapture = providers.gradleProperty("demoCapture").isPresent
android {
    namespace = "edu.bu.seatscout.wear"
    compileSdk = 36
    defaultConfig {
        applicationId = "edu.bu.seatscout"
        minSdk = 30
        targetSdk = 36
        versionCode = 2
        versionName = "0.2"
        val props = Properties()
        rootProject.file("local.properties").takeIf { it.isFile }?.inputStream()?.use(props::load)
        val key = providers.gradleProperty("MBTA_API_KEY").orElse(providers.environmentVariable("MBTA_API_KEY"))
            .getOrElse(props.getProperty("MBTA_API_KEY", "")).trim()
        buildConfigField("String", "MBTA_API_KEY", "\"" + key.replace("\\", "\\\\").replace("\"", "\\\"") + "\"")
    }
    buildFeatures { buildConfig = true }
    sourceSets["main"].kotlin.srcDir("../shared/src/main/kotlin")
    sourceSets["main"].res.srcDir("../shared/src/main/res")
    if (demoCapture) {
        sourceSets["test"].kotlin.srcDir("src/demo/kotlin")
        testOptions.unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation("androidx.core:core:1.15.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.google.android.gms:play-services-wearable:19.0.0")
}

if (demoCapture) {
    dependencies {
        testImplementation("junit:junit:4.13.2")
        testImplementation("org.robolectric:robolectric:4.16.1")
    }
    tasks.withType<Test>().configureEach {
        maxHeapSize = "512m"
        systemProperty("seatscout.demo", rootProject.file("../Demo/frames").absolutePath)
        systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
    }
}


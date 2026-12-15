plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("maven-publish")
}

group = "ai.xee"
version = "0.1.0"

android {
    namespace = "ai.xee.sdk"
    compileSdk = 36
    defaultConfig {
        minSdk = 23
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    publishing {
        singleVariant("release") { withSourcesJar() }
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    api("com.android.billingclient:billing:9.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("androidx.lifecycle:lifecycle-process:2.9.1")
    implementation("com.android.installreferrer:installreferrer:2.2")
    compileOnly("com.google.android.gms:play-services-ads-identifier:18.2.0")
    compileOnly("com.google.android.gms:play-services-appset:16.1.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}

afterEvaluate {
    publishing {
        publications {
            create<MavenPublication>("release") {
                from(components["release"])
                artifactId = "xee-android"
                pom {
                    name.set("Xee Android SDK")
                    description.set("Google Play subscriptions, paywalls, views and events for apps that use Xee.")
                    url.set("https://github.com/xee-ai/XeeSDK-Android")
                    licenses {
                        license {
                            name.set("MIT License")
                            url.set("https://github.com/xee-ai/XeeSDK-Android/blob/main/LICENSE")
                        }
                    }
                    scm { url.set("https://github.com/xee-ai/XeeSDK-Android") }
                }
            }
        }
        // The Maven repository served at https://www.xee.ai/maven: `./gradlew :xee:publishReleasePublicationToSiteRepository`,
        // then copy build/site-maven into the website's maven/ folder.
        repositories {
            maven {
                name = "site"
                url = uri(rootProject.layout.buildDirectory.dir("site-maven"))
            }
        }
    }
}

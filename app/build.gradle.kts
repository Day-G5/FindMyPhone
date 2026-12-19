import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// ---------------------------------------------------------------------------
// MONETIZATION CONFIG
// Debug builds ALWAYS use Google's public test IDs.
// Before a Play release, replace the RELEASE_* values below with your real
// AdMob IDs (or put them in keystore.properties / gradle.properties and read them here).
// ---------------------------------------------------------------------------
val testAdmobAppId = "ca-app-pub-3940256099942544~3347511713"
val testBannerId = "ca-app-pub-3940256099942544/9214589741"       // adaptive banner test unit
val testInterstitialId = "ca-app-pub-3940256099942544/1033173712" // interstitial test unit

val releaseAdmobAppId = (findProperty("ADMOB_APP_ID") as String?) ?: testAdmobAppId        // TODO real ID
val releaseBannerId = (findProperty("ADMOB_BANNER_ID") as String?) ?: testBannerId         // TODO real ID
val releaseInterstitialId = (findProperty("ADMOB_INTERSTITIAL_ID") as String?) ?: testInterstitialId // TODO real ID
if (findProperty("ADMOB_APP_ID") == null && gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) }) {
    logger.warn("WARNING: ADMOB_* properties not set - this release build uses Google TEST ad IDs and will earn nothing.")
}
val removeAdsProductId =(findProperty("IAP_REMOVE_ADS_ID") as String?) ?: "remove_ads"
val privacyPolicyUrl = (findProperty("PRIVACY_POLICY_URL") as String?) ?: "https://example.com/findphone/privacy" // TODO: host PRIVACY_POLICY.html and set the real URL

val isReleaseBuild = gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) }
if (isReleaseBuild && findProperty("PRIVACY_POLICY_URL") == null) {
    logger.warn("WARNING: PRIVACY_POLICY_URL not set - the in-app privacy link points to a placeholder. Play requires a real, public policy URL.")
}
// Opt in with -PSTRICT_RELEASE=true (or in ~/.gradle/gradle.properties) to make placeholder IDs fail the release build.
if (isReleaseBuild && findProperty("STRICT_RELEASE") == "true" && (findProperty("ADMOB_APP_ID") == null || findProperty("PRIVACY_POLICY_URL") == null)) {
    throw GradleException("STRICT_RELEASE: set ADMOB_APP_ID, ADMOB_BANNER_ID, ADMOB_INTERSTITIAL_ID and PRIVACY_POLICY_URL before building a release.")
}

val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) keystorePropsFile.inputStream().use { load(it) }
}

android {
    namespace = "com.dextral.findphone"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.dextral.findphone"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"
        buildConfigField("String", "IAP_REMOVE_ADS_ID", "\"$removeAdsProductId\"")
        buildConfigField("String", "PRIVACY_POLICY_URL", "\"$privacyPolicyUrl\"")
    }

    signingConfigs {
        if (keystorePropsFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            manifestPlaceholders["admobAppId"] = testAdmobAppId
            buildConfigField("String", "AD_BANNER_ID", "\"$testBannerId\"")
            buildConfigField("String", "AD_INTERSTITIAL_ID", "\"$testInterstitialId\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            manifestPlaceholders["admobAppId"] = releaseAdmobAppId
            buildConfigField("String", "AD_BANNER_ID", "\"$releaseBannerId\"")
            buildConfigField("String", "AD_INTERSTITIAL_ID", "\"$releaseInterstitialId\"")
            if (keystorePropsFile.exists()) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.play.services.ads)
    implementation(libs.ump)
    implementation(libs.billing.ktx)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.org.json) // android.jar's org.json is stubbed in JVM tests
}

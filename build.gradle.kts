// AGP 9 has built-in Kotlin, so there is no kotlin-android plugin here.
// The Compose compiler plugin's version also sets the Kotlin version.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
}

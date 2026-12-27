buildscript {
    dependencies {
        // O Android Gradle Plugin 9 já traz Kotlin; isto fixa a versão igual à dos plugins abaixo.
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}

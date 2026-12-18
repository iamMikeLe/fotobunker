plugins {
    `kotlin-dsl`
    id("org.jlleitschuh.gradle.ktlint") version "15.0.1"
}

repositories {
    mavenCentral()
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}

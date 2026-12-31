pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "parking-multi-app"
include(":core")

// Las reglas y los datos se prueban en cualquier equipo, sin el SDK de Android:
//   ./gradlew -PsoloJvm :core:jvmTest
if (!providers.gradleProperty("soloJvm").isPresent) {
    include(":android:app")
}

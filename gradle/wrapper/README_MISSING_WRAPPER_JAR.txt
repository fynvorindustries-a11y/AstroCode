gradlew / gradlew.bat are included, but gradle-wrapper.jar and gradle-wrapper.properties
are NOT (they weren't part of what I could obtain in this environment, and gradle-wrapper.jar
is a binary file I can't safely reconstruct).

To restore the wrapper, run this once from your own machine with Gradle installed:
    gradle wrapper --gradle-version 8.10

Until then, use your existing local Gradle install (`gradle build`) or build.sh (no network
needed - see its header comment for how to point it at local JavaFX/Gson/JUnit jars).

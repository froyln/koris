# Local candidate packaging

Use JDK 8 and the Gradle 4.10.3 wrapper. Build Koris and the matching LiteOptimizer integration checkout from frozen source inputs and cached dependencies. Keep the current versions; a packaging revision does not change the mod version.

```sh
JAVA_HOME=/usr/lib/jvm/java-8-openjdk ./gradlew reproducibleLitemod --offline -Pbuild_revision=106
```

Run the same task in the LiteOptimizer checkout with its frozen numeric revision, such as `-Pbuild_revision=24`. Install the files from each project's `build/reproducible/`, not an earlier `build/libs/` file. The task depends on the full build, including reobfuscation and Koris's `checkFinalPack`, then normalizes ZIP ordering and timestamps. Every file's contents remain those of the reobfuscated package. An explicit revision prevents generated `litemod.json` content from drifting between builds. ForgeGradle still advances its local `build.number` counter during configuration.

For the known ForgeGradle cached dependency-source ZIP remapping error, the existing local workaround is:

```sh
JAVA_HOME=/usr/lib/jvm/java-8-openjdk ./gradlew reproducibleLitemod --offline -Pbuild_revision=106 \
  -x liteloaderDeobfCompileRemapDepSourcesTask2 \
  -x liteloaderDeobfCompileRemapDepSourcesTask3
```

Use those exclusions only when the failure is in the dependency-source remapping tasks. They do not disable Java compilation, package checks, reobfuscation, or runtime errors. Preserve the failure log. Do not exclude failing compilation, Mixin processing, or validation tasks.

For a reproducibility check, create two separate source snapshots without copying `build/` or project `.gradle/` state. Include current integration edits, wrapper files, properties, and the frozen build counter. Build each with the same JDK, cached dependency bytes, and explicit revision. Compare complete `.litemod` SHA-256 hashes with `sha256sum`. Repeat runtime smoke tests using exactly those candidate files: LiteOptimizer alone, the pair with shaders Off, and the pair with the untouched reference shader pack. Hash installed files before launch. Matching archive hashes prove reproducibility for those frozen inputs and toolchain; they do not replace runtime validation or establish compatibility on other drivers.

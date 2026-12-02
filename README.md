<div align="center">

# Koris

**A planned shader-pack loader for Minecraft 1.12.2 on LiteLoader with shader selection in LiteOptimizer.**

</div>

---

## What is it?

Koris aims to let players choose and run supported legacy shader packs directly from LiteOptimizer's Video Settings. The current development build loads final-pass shader packs from folders or ZIPs and includes a selector for a compatible LiteOptimizer build.

## Documentation

**[Koris documentation](docs/README.md)**

## Planned features

- List local shader-pack folders and ZIP files.
- Apply a pack or turn shaders off from LiteOptimizer.
- Restore the previous working rendering mode if a pack fails to load.

## Requirements

The target client runs Minecraft 1.12.2, LiteLoader for 1.12.2, Java 8, and a compatible LiteOptimizer build for the integrated selector.

## Build from source

With `JAVA_HOME` set to a JDK 8 installation, run `./gradlew build`. The development artifact is `build/libs/koris-liteloader-1.12.2-0.1.0-dev.litemod`.

## Use a final-pass pack

Place a supported ZIP in the instance’s `shaderpacks/` directory and add `-Dkoris.shaderPack=example.zip` to the client Java arguments. See [Koris documentation](docs/README.md) for supported pack features.

## Select a shader pack

1. Install Koris and the LiteOptimizer build with Shader Packs integration in the LiteLoader instance.
2. Place a supported pack in the instance's `shaderpacks/` directory.
3. Open **Options → Video Settings → Shader Packs**, select a pack, and choose **Apply**.

## Dependencies

- [LiteLoader](https://www.liteloader.com/)
- [LiteOptimizer](https://github.com/froyln/LiteOptimizer) for the integrated shader selector.

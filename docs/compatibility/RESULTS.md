# Iris comparison on the GTX 1660 SUPER

**Partial compatibility.** Three original packs rendered all three vanilla dimensions. All nine combinations of pack and vanilla dimension compiled and linked on the test GPU. Image differences remain visible, so these results do not establish full Iris parity.

See the [test plan and ZIP hashes](../IRIS_COMPATIBILITY.md), [build instructions](../BUILD.md) and [captured log excerpts](checks.txt).

## Inputs

- Koris 0.1.0-dev revision 199, Minecraft 1.12.2, LiteLoader 1.12.2-SNAPSHOT, Java 8. Final candidate SHA-256 `78a1c460c49a4c96b75b427641c3bda95d698b4f527e0dfd3dd249d3bb364be3`. Matrix and timing build before the camera reset fix had SHA-256 `ed015cdc63f518caf7c7553bba561ff0d07bf15c76205910764c3683897cfc64`.
- Existing LiteOptimizer 1.0.0 bridge 2 binary, SHA-256 `1c9d9b9b648d15b6ac0a73ea0e98a06a2d16000d633fdbc595bd2ee6752ab501`. The client read this binary directly. The standalone shader compiler used existing development classes.
- Iris 1.7.2 with Sodium 0.5.11, Fabric Loader 0.18.4, Minecraft 1.20.1 and Java 17. Both clients ran on the GTX 1660 SUPER with NVIDIA 620.85.02 in separate X displays. The renderer reported OpenGL 4.6 for Koris and 3.2 for the Iris client.
- Fresh settings and default textures. No pack overrides. Iris identified the defaults as Custom, HIGH and high respectively. Koris loaded the packs' own defaults without forcing a named profile.
- Both clients used separate copies of the same flat test save at 960 × 540, four chunks, normal field of view, noon, clear skies and frozen daylight. Overworld camera position was (844, 35, -936), yaw 180°, pitch 25°. The scene included foliage, machinery, glass, water, stone bricks and an obsidian column.
- Minecraft 1.20.1 converted its private copy of the 1.12.2 save. The reference logged old recipe and sign conversion warnings. New textures, biome tints, fog and light propagation differ between these versions. A missing Pale Garden biome variable generated an Iris warning in Complementary.

## World observations

| Pack and dimension | Result | Observations |
| --- | --- | --- |
| Simplicissimus 1.2, Overworld | Partial | The sky shell removed a hard white band below the sky. Water remains more saturated and distant terrain less fogged than on Iris. |
| Complementary Reimagined r5.7.1, Overworld | Partial | Opaque terrain, glass, shadows and transparent water rendered. The front edge of the water is brighter and the cloud pattern differs. |
| Complementary, Nether | Partial | Netherrack, lava and fog rendered after the dimension change. The scene is darker on Koris. |
| Complementary, End | Partial | The island, pillars, crystals and sky rendered. The sky and terrain differ in brightness. |
| Photon 1.2a, Overworld | Partial | Selecting equivalent block IDs restored visible underwater geometry. Water remains greener and the platform warmer. The trace shows deferred4_a.csh immediately before deferred4. |
| Simplicissimus, Nether | Partial | The terrain is darker and cuts off abruptly in the distance. |
| Simplicissimus, End | Partial | The island and pillars rendered, with much darker stone than Iris. |
| Photon, Nether | Partial | Netherrack has stronger red contrast and the portal appears more transparent. |
| Photon, End | Partial | The sky rendered. The pillars appear brighter and more purple. See the camera transition check below. |
| Required tessellation control | Unsupported | Rejected during feature negotiation on a capable GPU. Simplicissimus remained active. |

Nether comparison used (102.5, 95, -110.5), yaw 0°, pitch 25°. End comparison used (80.5, 80, 0.5), yaw 90°, pitch 25°. The supplemental Nether runs used a repositioned copy of the save and a 30 FPS cap. Portal construction, the dragon and animated shader effects can differ between captures.

### Camera transition check

Photon retained the End spawn chamber and selection outline after a teleport to the island. Switching away and back cleared the image. The final build invalidates retained color history when the view entity changes or the viewpoint jumps more than 16 blocks between frames. This threshold also applies to fast continuous movement.

The final Photon retest ran inside `~/Dev/ai-desktop.sh` at 960 × 540. From the End chamber, switch from creative to spectator and run `/tp @p 80.5 80 0.5 90 25`. The old chamber and outline disappeared without a reload. Compare `verified-photon-end-history.png` (before), `verified-photon-end-reload.png` (workaround) and `verified-photon-end.png` (final build). The chamber itself still showed strong color banding. The other eight game comparisons and timing samples predate this fix. The final build repeated all nine standalone GPU compilation checks.

## Execution checks

The [GPU fixture](../../src/test/resources/koris-gpu/shaders) initializes a storage buffer, writes a custom image and reads both from another dispatch. Expected invocation counts are 48 and 96 after resize. The indirect pass must observe three groups at a four-byte offset. The test uses the same storage buffer for dispatch commands and results. Direct reuse produced a zero result on the second frame on this driver. Koris now copies the 12-byte command to a dedicated GPU buffer.

[GpuCheck](../../src/test/java/dev/froyln/koris/render/GpuCheck.java) reads back geometry and fullscreen pixels, checks target flips, clearing, blending and mipmap generation, and repeats compilation and disposal. It checks that a failed shader compile leaves the working program usable and that image units, an indexed buffer range and the indirect binding are restored. These checks cover the fixture's resources and bindings. They are not a driver-wide leak audit.

The render bridge does not submit patch primitives. Required tessellation fails before activation. Optional tessellation omits its defines and companion files. The negative fixture deliberately requests the feature even without patch sources.

## Scope and limitations

- When the 1.12 block table is empty, Koris can use the first flattened table for block IDs only. This leaves shader version macros and explicit legacy tables intact. Water and lava aliases include flowing variants. Blocks and entities absent from 1.12 cannot supply matching geometry or state. Unknown selectors are counted at load and available individually at debug level.
- The tests used default textures. Normal and specular samplers use the PBR atlas when available and neutral fallback textures otherwise. Custom PBR resource packs and non-vanilla dimensions remain unverified.
- Terrain overrides require the existing bridge 2 renderer. The older bridge rejected Complementary and preserved the active pack. The bridge 2 run used the binary identified above.
- The selected packs do not exercise every shader feature or profile. The tests do not establish performance or correctness on other drivers. Recheck affected rows after pack, driver, renderer or configuration changes.

## Reproduction and evidence

Two source snapshots produced the same Koris archive with JDK 8, Gradle 4.10.3 and `-Pbuild_revision=199`. Both used the two documented dependency-source exclusions. Neither compilation nor shader checks were skipped. The on-disk Koris archive loaded by the game had the same SHA-256.

The [log excerpts](checks.txt) include program order, the retained-pack error, selected dimensions and the hardware checks. The local build output in `build/compatibility/` contains the candidate archive and `iris-comparison.zip`. The evidence archive pairs `iris-*.png` and `verified-*.png` by scene. It also contains the checks and image hashes. The original packs, world data and renderer binary are not redistributed.

### Feature reporting

Koris checks the GL version or extension for compute, SSBOs, custom images, per-buffer blending, separate samplers and geometry stages. The driver reported 8 image units and 96 storage bindings. The pack format in this build accepts storage indices 0–31. Required unavailable features reject the candidate. Optional flags are defined only when enabled. Unknown flags remain unavailable. Tessellation stays disabled even on this GPU. Geometry stages are attached for the main shadow pass, gbuffers, numbered raster passes and final.

The loader distinguishes unsupported program names from missing hardware, checks indirect commands against declared buffer sizes and skips explicitly disabled companions before include expansion. A dimension-specific condition overrides the corresponding global condition. Explicit companion settings take precedence over inherited conditions. The CPU tests cover negotiation, nested sources, profiles and missing disabled sources.

### Measurements

Each row uses the median of three 120-interval means after discarding the first window. The heap column uses the median of the corresponding three Java heap snapshots. Color allocation estimates include the pack's color texture pairs and generated mipmaps. The measurements are descriptive. They include tracing overhead, virtual display presentation and normal garbage collection. The first shaders-off run overlapped a second build, so use the separate idle shaders-off run for comparison.

| Default settings | Mean interval, ms | Used heap, MiB | Color targets, MiB |
| --- | ---: | ---: | ---: |
| Shaders off, separate run | 29.32 | 296.12 | 0 |
| Simplicissimus | 35.01 | 398.72 | 25.71 |
| Complementary | 38.25 | 501.93 | 37.57 |
| Photon | 39.51 | 433.13 | 66.33 |

These measurements used the Overworld with VSync off, the frame limit set to Unlimited and tracing enabled. The hardware and display setup stayed fixed. Use the first four 960 × 540 Overworld samples for each pack in the log, before the weather test. The shaders-off comparison uses `idle.log`.

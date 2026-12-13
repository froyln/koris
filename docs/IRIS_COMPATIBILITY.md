# Iris shader pack compatibility plan

Target Minecraft 1.12.2, Java 8, LiteLoader and the matching LiteOptimizer build. Run unmodified shader packs. Use a pinned Iris release as the behavioral reference. Track compatibility per pack version, profile, dimension and GPU. A successful compile alone does not establish compatibility.

## 1. Establish a baseline

- [x] Pin the Iris release, reference Minecraft version, both local mod revisions and driver versions. Record pack ZIP hashes and settings. Start with a legacy control, a mainstream multipass pack, a compute-heavy pack and a pack requiring an unsupported feature. Confirm each positive case works on Iris first.
- [x] Run `./gradlew checkFinalPack --offline` with JDK 8 in a disposable checkout. Gradle advances `build.number`. Follow [packaging instructions](BUILD.md) for game tests.
- [x] Capture logs and screenshots on both clients. Match camera, scene, time, weather and resolution. Use equivalent scenes across Minecraft versions. Record unavoidable differences in blocks and lighting.

### Test inputs and results

- Reference selected for game tests is Iris 1.7.2 on Minecraft 1.20.1. The local JAR has SHA-256 `00155661a0b28c92ddbbab914aa07bfb300e835aa6f60b161cacd48ff0e8172f`.
- Koris started at `6529a53996f16e56c7de37189bd35cfca7e5393c`. LiteOptimizer was at `8b5654cdd63a0ea237487d0bfcc1f0e4281da1a9` with local changes. The tests used an existing renderer binary with bridge version 2. Its hash identifies the tested build independently of the working tree.
- The host reported GeForce GTX 1660 SUPER, NVIDIA 620.85.02 and OpenGL 4.6.
- Both the baseline and updated CPU suite passed in a disposable source copy with JDK 8. The first run failed in `liteloaderDeobfCompileRemapDepSourcesTask2` with an invalid ZIP entry size. Both passing runs used the two source-remapping exclusions in [BUILD.md](BUILD.md).

[Test report and evidence](compatibility/RESULTS.md) cover the selected default profiles. All three packs loaded from the original ZIPs, compiled and linked for the three vanilla dimensions. World comparisons cover all nine pack and dimension combinations. All have visual differences. The negative control is the [required tessellation fixture](../src/test/resources/koris-required-tessellation/shaders/shaders.properties).

| Pack | SHA-256 | Iris game | Koris game |
| --- | --- | --- | --- |
| Simplicissimus_v1.2.zip | `9912ab9a3a2fedad5be1a026cd92b38a828c38d0c4b1b4db94b810f9065c1f77` | Rendered | Partial |
| ComplementaryReimagined_r5.7.1.zip | `24a20634a7832d422d3cd5023be16829f26840e25c69404dd418306ea79f63f0` | Rendered | Partial |
| photon_v1.2a.zip | `a7134a10138f6e5fe523dafa23bd266ba2e53621ac65a5e23294fe9a125b9d73` | Rendered | Partial |

Exit when every selected pack has a reproducible result. Classify failures by discovery, preprocessing, compilation, linking, execution or visual mismatch.

## 2. Make feature reporting reliable

- [x] Trace each feature from PackEnvironment and PackDiagnostics through FinalPack, ProgramSet and the renderer. Compare advertised features, hardware checks and active code paths. Reconcile stale unsupported-stage messages with actual behavior.
- [x] Extend PackEnvironmentCheck, PreprocessorCheck and ProgramGraphCheck with paired required and optional cases. Cover includes, macros, profiles, disabled programs and dimension overrides.
- [x] Report the failing file, program, feature and hardware limit. Preserve the previous working pack on failure.

Exit when required unsupported features fail clearly, optional features use the pack's fallback and disabled stages cannot break loading.

## 3. Verify GPU execution and fix gaps

- [x] Build small diagnostic packs with predictable output. Trace PassPlan, PackPrograms and WorldPostProcess for pass order, target flips, clears, blending, mipmaps and resize behavior.
- [x] Exercise ComputePass with fixed, relative and indirect dispatch. Write known values through ImageResources and StorageBuffers. Read them in a later pass to verify bindings and memory barriers.
- [x] Verify ShaderProgram geometry output reaches the framebuffer. For tessellation, trace patch primitive submission and vertex counts through LiteOptimizer. Add missing draw support or disable the feature until the test passes.
- [x] Check shader reload, resize and failed compilation for leaked resources and stale OpenGL state.

Exit when each advertised stage produces expected pixels on supported hardware and fails safely on unsupported hardware. Add a regression case for each fix.

## 4. Match world rendering

- [x] Prioritize failures affecting the most baseline packs. Compare terrain attributes, block and entity aliases, PBR textures, uniforms, depth copies and shadow maps with the pinned reference.
- [x] Test opaque blocks, foliage, entities, hands, water, particles, sky and weather. Verify pass selection and ordering across Overworld, Nether and End.
- [x] Document features depending on newer Minecraft data or external mods. Implement mappings where equivalent data exists. Record remaining limitations per pack.

Exit when reviewed scenes have no unexplained missing geometry, broken shadows, flicker or incorrect transparency.

## 5. Release and maintain

- [x] Repeat the matrix on the development machine using its installed GPU and driver. Test shaders off, pack switching, world changes and return to menu.
- [x] Run CPU checks on every change. Run GPU fixtures and real-pack comparisons before release. Record frame times and memory against the baseline on the same hardware.
- [x] Publish results as verified, partial, unsupported or untested. Link evidence and known issues. Rerun affected rows when Iris, packs, drivers or rendering code change.

Release only verified rows as supported. Keep broader compatibility claims tied to the tested versions and configurations.

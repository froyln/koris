# Koris documentation

## Runtime design

Koris is a planned client-side LiteLoader mod for Minecraft 1.12.2 and Java 8. Koris owns pack discovery, settings, GLSL compilation and the render pipeline. LiteOptimizer owns its Video Settings screen and optimized terrain renderer. The integration targets LiteOptimizer 1.0.0, whose standard Video Settings button opens `SodiumOptionsGUI` directly. The integration build offers an optional Shader Packs button that opens Koris's selector and returns to that screen.

Koris reads folders and ZIPs with a top-level `shaders/` directory from the instance's `shaderpacks/` directory. The current build supports ordered deferred and composite passes, a final pass, an optional terrain pass, and a depth-only shadow pass from the legacy OptiFine shader-pack format. [OptiFine shader properties reference](https://github.com/sp614x/optifine/blob/master/OptiFineDoc/doc/shaders.properties)

## Rendering compatibility

Enabled packs need hooks into world rendering and LiteOptimizer terrain drawing because LiteOptimizer submits its own terrain meshes. The hook wraps the shared Minecraft terrain call, which also reaches LiteOptimizer’s fixed-function renderer. Packs that use extended terrain inputs need the matching integration build. The renderer selects the layout at a world-pass boundary and rebuilds chunk meshes when the layout or alias table changes. Pack changes must prepare and validate GPU resources before replacing the active pipeline. With shaders off, the existing rendering path continues without Koris shader passes.

Iris provides a reference for the pack-selection workflow and shader-pack behavior. [Iris](https://github.com/IrisShaders/Iris)

## Build and installation status

Build with JDK 8 and the included Gradle 4.10.3 wrapper using `./gradlew build`. The build uses ForgeGradle 2.3 and MCP stable_39. Add `--offline` after dependencies are cached. Run the build again after Gradle's `runClient` task before taking an artifact from `build/libs/`; the development task can replace the reobfuscated package.

For repeatable local candidate packages with a frozen revision and normalized ZIP metadata, see [Local candidate packaging](BUILD.md).

Install `build/libs/koris-liteloader-1.12.2-0.1.0-dev.litemod` in an isolated Minecraft 1.12.2 LiteLoader instance under `mods/1.12.2/`. Enter a singleplayer world. The client log should show `Koris 0.1.0-dev loaded` and `Koris world render hook reached`. Repeat with LiteOptimizer 1.0.0 installed to verify that the render hook runs alongside its terrain renderer.

The development build defaults to normal rendering. Add `-Dkoris.diagnosticTerrain=true` to the client Java arguments and restart to enable the magenta terrain test. The diagnostic uses OpenGL 2.0 compatibility GLSL and logs once per terrain layer. 

Add `-Dkoris.diagnosticWorld=true` to test the final pass. With Minecraft framebuffers enabled and an OpenGL 3.0 compatibility context, Koris copies Minecraft's completed world color buffer to a scratch texture and applies a sepia tint before the HUD. The pass leaves world depth available to Minecraft. Anaglyph mode bypasses the diagnostic. Resize the client to check that the scratch target follows the display size.


## Select a pack in LiteOptimizer

With both integration builds installed, open **Options → Video Settings → Shader Packs**. Resolve pending LiteOptimizer options with Apply or Undo first. The selector lists folder and ZIP candidates, shows the active pack, and accepts Up/Down, Enter to apply, and Escape to cancel. Use **Open Shader Pack Folder** to create and open the current instance’s folder without changing the selected pack. Folder-opening failures appear in the selector. Choose Off and apply to restore normal rendering. If a pack fails to load, the selector shows an error and the previous working pack stays active.

## Load a final-pass pack

1. Place the pack folder or ZIP in the Minecraft instance's `shaderpacks/` folder. Include `shaders/final.vsh` and `shaders/final.fsh`, or their Overworld overrides under `shaders/world0/`.
2. Add `-Dkoris.shaderPack=example.zip` to the client Java arguments, using the exact folder or ZIP filename. Restart and enter a world. The log shows the loaded pack or the reason the pass was disabled.
3. Use an empty Java argument (`-Dkoris.shaderPack=`) to render normally for the current launch.

Final passes can read scene color from `colortex0`, `gcolor`, or `texture`. Supported float uniforms are `viewWidth`, `viewHeight`, and `aspectRatio`. Use compatibility GLSL and `gl_MultiTexCoord0` for screen UVs. Quoted includes resolve relative to the source file, or to the pack's `shaders/` directory when they begin with `/`. For supported programs, `shaders/world0/` sources override the matching root sources in the Overworld; missing sources fall back to the root. Relative includes use the selected source’s directory, while rooted includes still use `shaders/`. Pack properties remain at the root. Nether and End rendering remains disabled. Koris rejects unsupported pipeline stages, other dimension layouts, unsupported pack properties, and unsupported active uniforms. The selector saves successful changes and Off in `config/koris-pack.txt`. The Java argument overrides that selection for the current launch. Support for additional terrain attributes, depth textures and color targets is in development.

The GLSL 1.20 grayscale example from MinecraftShaderProgramming is the initial compatibility reference. [Tutorial 1 - Final Shader Program](https://github.com/saadam1n/MinecraftShaderProgramming/tree/4cb58a958c84cfd5c484195769040f82cca6265b/Tutorial%201%20-%20Final%20Shader%20Program)


An optional `shaders/gbuffers_terrain.vsh` and `shaders/gbuffers_terrain.fsh` pair can shade opaque and cutout terrain. Use GLSL compatibility vertex inputs, atlas sampler `texture` or `tex`, lightmap sampler `lightmap`, and color targets 0–3. The terrain pass uses the existing Minecraft depth and color targets. Koris parses `shaders/block.properties` from either pack format. Block selectors can use a namespace, state-value lists, and `MC_VERSION` comparisons with `#else` and `#endif`. The resolver selects the first matching alias per registered block state. Unknown blocks and property selectors that do not match a state stay unmapped. Terrain, water and shadow shaders can read the resolved alias in `mc_Entity.x`. Unmapped states use the vanilla numeric block ID. The extended layout also supplies the quad’s atlas UV midpoint in `mc_midTexCoord.st` and its geometric normal in `gl_Normal`. LiteOptimizer uses its ordinary 28-byte layout with shaders off.

Terrain and final programs can read `gbufferModelView`, `gbufferProjection`, their inverse matrices, and the interpolated `cameraPosition`. Koris samples these before dispatching terrain so the matrices describe the world camera rather than an individual chunk.

## Shadow depth diagnostic

With the matching LiteOptimizer integration build, add `-Dkoris.diagnosticShadow=true` and enter a world. Koris draws uploaded solid terrain into a depth texture from a fixed orthographic light view. The diagnostic logs when the depth test passes. It requires OpenGL 3.0 and is disabled by default. The fixed-light diagnostic captures depth without a pack.

A pack can add `shadow.vsh` and `shadow.fsh` to draw solid, cutout, and translucent terrain into the depth texture. In terrain programs, read `shadowtex0` for all casters or `shadowtex1` for the opaque and cutout snapshot. Both are `sampler2DShadow` uniforms. Use `shadowProjection` and `shadowModelView` to transform camera-relative world coordinates. The inverse uniforms `shadowProjectionInverse` and `shadowModelViewInverse` are available in both the shadow caster and terrain programs. Cutout shadow draws apply the compatibility alpha test at 0.1, so packs can preserve atlas transparency through fragment alpha or explicit discard. This path uses the current celestial angle and uploaded terrain meshes. The shadow program receives integer `blockEntityId = -1` for these terrain-only draws; block entity casters are not rendered. Packs can set literal `shadowMapResolution` and `shadowDistance` constants. The defaults are 512×512 and a 48-block orthographic half-width. The texture size must fit the GPU and cannot exceed 8192. The half-width must be positive and no greater than 512 blocks. A terrain program can read `shadowcolor0` to sample the caster’s RGBA color. Koris also translates the legacy `sampler2DShadow shadowcolor0` declaration with direct `shadow2D(shadowcolor0, position)` calls into ordinary color sampling. The target clears to white and stores the nearest caster’s output. Entity casters, extra shadow color targets, and shadow color format overrides remain in development.


## Deferred and composite passes

Supply paired `deferred[1–99].vsh/.fsh` or `composite[1–99].vsh/.fsh` files. The unnumbered program runs first, then numbered programs run in ascending order. Deferred programs run before translucent terrain. Composite programs run before final. Each reads the previous color through `colortex0`. `DRAWBUFFERS` and `RENDERTARGETS` route terrain and screen outputs to targets 0–3. Deferred programs sample the opaque scene through `depthtex1`; later screen passes read opaque depth from `depthtex1` and translucent scene depth from `depthtex0`. After the first-person draw, Koris merges hand depth into both snapshots while preserving world depth outside the hand, so translucent materials behind a held item do not composite over it. Packs with a water program write translucent depth. The vanilla translucent path retains Minecraft’s default depth-write behavior. Screen passes can read `colortex1` through `colortex3`. Auxiliary targets clear to zero each frame unless the pack declares `const bool colortexNClear = false;`. They support RGBA8, RGB16, and RGBA16 storage. Retained targets reset on world change, resize, or pack selection. Target 0 uses Minecraft's scene color texture. Terrain writes auxiliary targets alongside scene color and shares Minecraft’s depth buffer.

Terrain and screen programs can read `gbufferPreviousModelView`, `gbufferPreviousProjection`, `previousCameraPosition`, `frameCounter`, `frameTime` and `frameTimeCounter`. The first captured frame after a world, pack or size change uses the current camera as its previous camera. [OptiFine uniform reference](https://github.com/sp614x/optifine/blob/master/OptiFineDoc/doc/shaders.txt)


An optional `gbuffers_water.vsh` and `gbuffers_water.fsh` pair handles the translucent terrain layer, including stained glass and water. It accepts the same compatibility inputs as terrain. Scene color uses the existing translucent blend mode, while writes to auxiliary attachments replace their values. The water program can write depth so later shaders can compare translucent scene depth and opaque depth. Packs without this program use ordinary translucent rendering. Koris resolves draw-target declarations under `#ifdef translucency` and `#ifndef translucency`. Conflicting declarations in other unresolved preprocessor branches produce a pack error.

Shader programs can read `near` and `far` from the active perspective projection, `eyeAltitude` and `isEyeInWater` from the view entity, and the current `rainStrength`, `sunAngle`, `worldTime`, `fogMode`, `fogColor`, and `skyColor`. The eye-material uniform uses 0 for air or other materials, 1 for water, and 2 for lava.

`sunAngle` uses the shader-pack cycle: sunrise is 0, noon is 0.25, sunset is 0.5, and midnight is 0.75. Celestial directions and shadow matrices retain Minecraft's celestial rotation.

Color format directives apply to `colortex0` as well as auxiliary targets. A pack requesting `RGB16` or `RGBA16` keeps that precision through world rendering and screen-pass copies. Koris restores the main framebuffer's previous format when the pipeline is replaced, disabled, or paused outside the Overworld.

The `sunPosition`, `moonPosition`, `upPosition`, and `shadowLightPosition` uniforms are eye-space directions scaled to 100 units. Camera translation does not affect them. The shadow-light direction uses the same rotation as the shadow pass. [OptiFine uniform reference](https://github.com/sp614x/optifine/blob/master/OptiFineDoc/doc/shaders.txt)


## Custom shader uniforms

`shaders.properties` can define `variable.<type>.<name>` and `uniform.<type>.<name>` expressions. Supported types are float, int, bool and vec2–vec4. Expressions compile into GLSL when a shader declares a matching uniform. Koris evaluates dependencies in order at the start of each shader invocation. Property variables use internal names so shader-local variables and function parameters remain intact. They support arithmetic, GLSL functions, vector components, legacy matrix selectors, simple integer modulo, and OptiFine-style `if(condition, value, ..., fallback)`. Input uniforms include the camera inverse matrix, frame index, view size, sun angle, and celestial vectors. Screen and slider metadata is accepted. Unsupported behavioral property keys produce a pack error.

The `texture.gbuffers.gaux1` property can bind a PNG from Minecraft’s `textures/` resources to the `gaux1` terrain, water, and cloud sampler. For example, use `texture.gbuffers.gaux1=minecraft:textures/environment/clouds.png`. Minecraft's texture manager owns the texture and applies resource-pack overrides. Pack application reports an error if the mapped resource cannot load.


Paired `gbuffers_skybasic` vertex and fragment shaders can shade the Overworld sky dome, sunrise, stars, and horizon geometry. The `gbuffers_skytextured` pair shades the sun and moon quads when the corresponding textures are enabled. Both use the compatibility vertex inputs and can write color targets 0–3. The textured stage samples the bound celestial texture through `texture` or `tex`. Packs with a shadow pass can declare a finite literal `sunPathRotation` in degrees; the default is 0. This rotates the celestial path, position uniforms, and shadow camera together.

Paired `gbuffers_basic` shaders can shade the block selection outline. Paired `gbuffers_beaconbeam` shaders can shade active beacon beams and route their outputs to color targets 0–3. The beam stage can sample the bound beam texture through `texture` or `tex`.

Paired `gbuffers_entities` shaders can shade world entity draws, including their multipass geometry. The glowing outline framebuffer and inventory previews use their existing render paths. Paired `gbuffers_hand` shaders shade first-person hands and held items before the final pass. Both stages can write color targets 0–3 and receive the pack shadow textures when available.

Paired `gbuffers_textured` and `gbuffers_textured_lit` shaders can shade Minecraft's ordinary and lit particle draws. Paired `gbuffers_weather` shaders can shade the rain and snow draw. These stages can write color targets 0–3. Koris accepts root `gbuffers_solid.vsh` and `gbuffers_solid.fsh` as include sources shared by the draw programs.

A paired `gbuffers_clouds.vsh` and `gbuffers_clouds.fsh` can shade vanilla cloud geometry and write color targets 0–3. The cloud stage honors the Minecraft cloud setting. Current geometry stages run once per draw, so `instanceId` is 0.

Use `program.<deferred-or-composite-stage>.enabled` to gate a fullscreen pass on the shader source’s default option flags. The expression supports `!`, `&&`, `||`, parentheses, and boolean literals. Koris reads unconditional defines from the expanded vertex and fragment source. A disabled stage is skipped before GLSL compilation. Pack option overrides and conditions that depend on conditional GLSL definitions remain outside this subset.

Set `vignette=false` to suppress Minecraft’s vignette while the pack is active. Other HUD elements still render normally. When shaders are off or the pack omits this property, Minecraft’s graphics setting controls the vignette. Set `sun=false` or `moon=false` to hide the corresponding vanilla sky texture while the pack is active. Both default to visible. These switches leave celestial positions and shadow lighting available to shaders.

With the matching LiteOptimizer build, `separateAo=true` puts terrain block ambient occlusion in vertex alpha and keeps it out of vertex RGB. RGB retains the baked quad color and block tint. The setting applies to smooth-lit blocks on layers shaded by the pack. With `oldLighting=false`, the matching renderer removes directional shade recorded by vanilla’s block model baker from pack-shaded terrain. Block tint and ambient occlusion still apply. Both properties leave layers outside the pack’s geometry passes on ordinary lighting. Changing either setting rebuilds terrain meshes at the next world render pass.

See the [Iris shader pack compatibility plan](IRIS_COMPATIBILITY.md) for milestones and verification criteria.

package dev.froyln.koris.shaderpack;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Declarative registry of legacy-relevant shader stages and fallback edges from pinned Iris I3.
 * Separates graph identity/fallback from 1.12.2 draw ownership support.
 */
public enum ProgramId {
    SHADOW(Group.SHADOW, "shadow", null, true, true),
    SHADOW_SOLID(Group.SHADOW, "shadow_solid", SHADOW, true, true),
    SHADOW_CUTOUT(Group.SHADOW, "shadow_cutout", SHADOW, true, true),
    SHADOW_WATER(Group.SHADOW, "shadow_water", SHADOW, true, true),
    SHADOW_ENTITIES(Group.SHADOW, "shadow_entities", SHADOW, true, false),
    SHADOW_LIGHTNING(Group.SHADOW, "shadow_lightning", SHADOW_ENTITIES, true, false),
    SHADOW_BLOCK(Group.SHADOW, "shadow_block", SHADOW, true, false),

    BASIC(Group.GBUFFERS, "gbuffers_basic", null, true, false),
    TEXTURED(Group.GBUFFERS, "gbuffers_textured", BASIC, true, false),
    TEXTURED_LIT(Group.GBUFFERS, "gbuffers_textured_lit", TEXTURED, true, false),
    SKY_BASIC(Group.GBUFFERS, "gbuffers_skybasic", BASIC, true, false),
    SKY_TEXTURED(Group.GBUFFERS, "gbuffers_skytextured", TEXTURED, true, false),
    CLOUDS(Group.GBUFFERS, "gbuffers_clouds", TEXTURED, true, false),

    TERRAIN(Group.GBUFFERS, "gbuffers_terrain", TEXTURED_LIT, true, true),
    TERRAIN_SOLID(Group.GBUFFERS, "gbuffers_terrain_solid", TERRAIN, true, true),
    TERRAIN_CUTOUT(Group.GBUFFERS, "gbuffers_terrain_cutout", TERRAIN, true, true),
    DAMAGED_BLOCK(Group.GBUFFERS, "gbuffers_damagedblock", TERRAIN, true, false),

    BLOCK(Group.GBUFFERS, "gbuffers_block", TERRAIN, true, false),
    BLOCK_TRANSLUCENT(Group.GBUFFERS, "gbuffers_block_translucent", BLOCK, true, false),
    BEACON_BEAM(Group.GBUFFERS, "gbuffers_beaconbeam", TEXTURED, true, false),
    ITEM(Group.GBUFFERS, "gbuffers_item", TEXTURED_LIT, true, false),

    ENTITIES(Group.GBUFFERS, "gbuffers_entities", TEXTURED_LIT, true, false),
    ENTITIES_TRANSLUCENT(Group.GBUFFERS, "gbuffers_entities_translucent", ENTITIES, true, false),
    LIGHTNING(Group.GBUFFERS, "gbuffers_lightning", ENTITIES, true, false),
    PARTICLES(Group.GBUFFERS, "gbuffers_particles", TEXTURED_LIT, true, false),
    PARTICLES_TRANSLUCENT(Group.GBUFFERS, "gbuffers_particles_translucent", PARTICLES, true, false),
    ENTITIES_GLOWING(Group.GBUFFERS, "gbuffers_entities_glowing", ENTITIES, true, false),
    ARMOR_GLINT(Group.GBUFFERS, "gbuffers_armor_glint", TEXTURED, true, false),
    SPIDER_EYES(Group.GBUFFERS, "gbuffers_spidereyes", TEXTURED, true, false),

    HAND(Group.GBUFFERS, "gbuffers_hand", TEXTURED_LIT, true, false),
    WEATHER(Group.GBUFFERS, "gbuffers_weather", TEXTURED_LIT, true, false),
    WATER(Group.GBUFFERS, "gbuffers_water", TERRAIN, true, true),
    HAND_WATER(Group.GBUFFERS, "gbuffers_hand_water", HAND, true, false),

    FINAL(Group.FINAL, "final", null, true, false);

    public enum Group {
        SHADOW,
        GBUFFERS,
        FINAL
    }

    private static final Map<String, ProgramId> BY_SOURCE_NAME;

    static {
        Map<String, ProgramId> map = new LinkedHashMap<>();
        for (ProgramId id : values()) {
            map.put(id.sourceName, id);
        }
        BY_SOURCE_NAME = Collections.unmodifiableMap(map);
    }

    public final Group group;
    public final String sourceName;
    public final ProgramId fallback;
    public final boolean supportedInLegacy;
    public final boolean chunkAttributes;

    ProgramId(Group group, String sourceName, ProgramId fallback,
              boolean supportedInLegacy, boolean chunkAttributes) {
        this.group = group;
        this.sourceName = sourceName;
        this.fallback = fallback;
        this.supportedInLegacy = supportedInLegacy;
        this.chunkAttributes = chunkAttributes;
    }

    public static ProgramId fromSourceName(String name) {
        return BY_SOURCE_NAME.get(name);
    }
}

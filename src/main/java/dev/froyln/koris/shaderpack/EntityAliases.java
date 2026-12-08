package dev.froyln.koris.shaderpack;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.effect.EntityLightningBolt;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.ResourceLocation;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class EntityAliases {
    private static final Pattern RULE = Pattern.compile("entity\\.([0-9]{1,6})\\s*=\\s*(.*)");

    private final Map<String, Integer> ids = new HashMap<>();

    EntityAliases(String text, Map<String, String> defines) {
        if (text == null || text.isEmpty()) {
            return;
        }
        String active = ShaderPreprocessor.preprocessProperties(text, defines);
        String[] rawLines = active.split("\\R");
        for (int idx = 0; idx < rawLines.length; idx++) {
            String trimmed = rawLines[idx].trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("!")) {
                continue;
            }
            StringBuilder logical = new StringBuilder(trimmed);
            while (logical.length() > 0 && logical.charAt(logical.length() - 1) == '\\' && idx + 1 < rawLines.length) {
                logical.setLength(logical.length() - 1);
                String next = "";
                while (idx + 1 < rawLines.length) {
                    idx++;
                    String cand = rawLines[idx].trim();
                    if (!cand.isEmpty() && !cand.startsWith("#") && !cand.startsWith("!")) {
                        next = cand;
                        break;
                    }
                }
                if (!next.isEmpty()) {
                    logical.append(' ').append(next);
                }
            }
            String line = logical.toString().trim();
            Matcher match = RULE.matcher(line);
            if (!match.matches()) {
                continue;
            }
            String rhs = match.group(2).trim();
            if (rhs.isEmpty()) {
                continue;
            }
            int id = Integer.parseInt(match.group(1));
            for (String token : rhs.split("\\s+")) {
                if (token.isEmpty()) continue;
                String key = token.contains(":") ? token : "minecraft:" + token;
                ids.putIfAbsent(key, id);
            }
        }
    }

    public int resolve(Entity entity) {
        if (ids.isEmpty() || entity == null) {
            return -1;
        }
        if (entity instanceof EntityPlayer) {
            Minecraft client = Minecraft.getMinecraft();
            if (client != null && entity == client.player) {
                Integer current = ids.get("minecraft:current_player");
                if (current != null) {
                    return current;
                }
            }
            Integer player = ids.get("minecraft:player");
            return player != null ? player : -1;
        }
        if (entity instanceof EntityLightningBolt) {
            Integer bolt = ids.get("minecraft:lightning_bolt");
            return bolt != null ? bolt : -1;
        }
        ResourceLocation key = EntityList.getKey(entity);
        if (key == null) {
            return -1;
        }
        Integer id = ids.get(key.toString());
        return id != null ? id : -1;
    }
}

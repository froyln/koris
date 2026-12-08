package dev.froyln.koris.shaderpack;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ItemAliases {
    private static final Pattern RULE = Pattern.compile("item\\.([0-9]{1,6})\\s*=\\s*(.*)");

    private final Map<String, Integer> ids = new HashMap<>();

    ItemAliases(String text, Map<String, String> defines) {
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
                String key = normalizeItemToken(token);
                ids.putIfAbsent(key, id);
            }
        }
    }

    private static String normalizeItemToken(String token) {
        // Numeric item id: "50" or "351:15"
        if (token.matches("[0-9]+(?::[0-9]+)?")) {
            return "#" + token;
        }
        // Namespaced: "minecraft:torch" or "minecraft:dye:15"
        int firstColon = token.indexOf(':');
        if (firstColon < 0) {
            return "minecraft:" + token;
        }
        // Check if "torch:0" (no namespace, just :meta)
        String afterFirst = token.substring(firstColon + 1);
        if (afterFirst.matches("[0-9]+")) {
            return "minecraft:" + token;
        }
        return token;
    }

    public int resolve(ItemStack stack) {
        if (ids.isEmpty() || stack == null || stack.isEmpty()) {
            return -1;
        }
        Item item = stack.getItem();
        int meta = stack.getMetadata();
        ResourceLocation key = Item.REGISTRY.getNameForObject(item);
        if (key != null) {
            String base = key.toString();
            Integer withMeta = ids.get(base + ":" + meta);
            if (withMeta != null) {
                return withMeta;
            }
            Integer exact = ids.get(base);
            if (exact != null) {
                return exact;
            }
        }
        int numericId = Item.getIdFromItem(item);
        if (numericId >= 0) {
            Integer numMeta = ids.get("#" + numericId + ":" + meta);
            if (numMeta != null) {
                return numMeta;
            }
            Integer num = ids.get("#" + numericId);
            if (num != null) {
                return num;
            }
        }
        return -1;
    }

    @SuppressWarnings("deprecation")
    public static int blockLightValue(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return 0;
        }
        if (stack.getItem() instanceof ItemBlock) {
            Block block = ((ItemBlock) stack.getItem()).getBlock();
            try {
                return block.getStateFromMeta(stack.getMetadata()).getLightValue();
            } catch (RuntimeException ignored) {
                return block.getDefaultState().getLightValue();
            }
        }
        return 0;
    }
}

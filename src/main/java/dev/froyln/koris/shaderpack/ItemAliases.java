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
        for (String raw : active.split("\\R")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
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
                String key = token.contains(":") ? token : "minecraft:" + token;
                ids.putIfAbsent(key, id);
            }
        }
    }

    public int resolve(ItemStack stack) {
        if (ids.isEmpty() || stack == null || stack.isEmpty()) {
            return -1;
        }
        ResourceLocation key = Item.REGISTRY.getNameForObject(stack.getItem());
        if (key == null) {
            return -1;
        }
        Integer id = ids.get(key.toString());
        return id != null ? id : -1;
    }

    @SuppressWarnings("deprecation")
    public static int blockLightValue(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return 0;
        }
        if (stack.getItem() instanceof ItemBlock) {
            Block block = ((ItemBlock) stack.getItem()).getBlock();
            return block.getDefaultState().getLightValue();
        }
        return 0;
    }
}

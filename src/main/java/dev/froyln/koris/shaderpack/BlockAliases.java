package dev.froyln.koris.shaderpack;

import net.minecraft.block.Block;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.BlockRenderLayer;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class BlockAliases {
    private static final int MC_VERSION = 11202;
    private static final Pattern CONDITION = Pattern.compile("#\\s*if\\s+MC_VERSION\\s*(>=|<=|==|!=|>|<)\\s*(\\d{1,8})");
    private static final Pattern RULE = Pattern.compile("block\\.([0-9]{1,5})\\s*=\\s*(.*)");
    private static final Pattern LAYER_RULE = Pattern.compile("layer\\.(solid|cutout|cutout_mipped|translucent)\\s*=\\s*(.*)");
    private static final Pattern NAMESPACE = Pattern.compile("[a-z0-9_.-]+");
    private static final Pattern BLOCK_PATH = Pattern.compile("[a-z0-9_./-]+");
    private static final Pattern STATE = Pattern.compile("([a-z0-9_]+)=([a-z0-9_,-]+)");

    private final Map<String, List<Alias>> blocks = new HashMap<>();
    private final Map<String, List<LayerAlias>> layers = new HashMap<>();
    private final List<String> diagnostics = new ArrayList<>();
    private int nextOrder;
    private int nextLayerOrder;

    static BlockAliases fromProperties(String text, Map<String, String> defines) throws IOException {
        BlockAliases legacy = new BlockAliases(ShaderPreprocessor.preprocessProperties(text, defines));
        if (!legacy.blocks.isEmpty() || !text.contains("MC_VERSION")) return legacy;

        // Some packs leave the pre-flattening branch empty. Only import their block IDs.
        Map<String, String> flattened = new LinkedHashMap<>(defines);
        flattened.put("MC_VERSION", "11300");
        BlockAliases modern = new BlockAliases(ShaderPreprocessor.preprocessProperties(text, flattened));
        legacy.blocks.putAll(modern.blocks);
        legacy.copyMissing("water", "flowing_water");
        legacy.copyMissing("lava", "flowing_lava");
        legacy.copyMissing("grass_block", "grass");
        legacy.copyMissing("stone_bricks", "stonebrick");
        return legacy;
    }

    private void copyMissing(String modern, String legacy) {
        List<Alias> rules = forBlock("minecraft:" + modern);
        if (!rules.isEmpty()) blocks.putIfAbsent("minecraft:" + legacy, rules);
    }

    BlockAliases(String text) throws IOException {
        Deque<Branch> branches = new ArrayDeque<>();
        boolean active = true;
        int lineNumber = 0;
        String[] rawLines = text.split("\\R");
        for (int idx = 0; idx < rawLines.length; idx++) {
            lineNumber = idx + 1;
            StringBuilder logical = new StringBuilder(rawLines[idx].trim());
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
            Matcher condition = CONDITION.matcher(line);
            if (condition.matches()) {
                if (branches.size() >= 24) {
                    throw error(lineNumber, "Too many nested conditions");
                }
                boolean match = compare(condition.group(1), Integer.parseInt(condition.group(2)));
                branches.push(new Branch(active, match));
                active &= match;
            } else if (line.matches("#\\s*else")) {
                if (branches.isEmpty() || branches.peek().sawElse) {
                    throw error(lineNumber, "Unexpected #else");
                }
                Branch branch = branches.peek();
                branch.sawElse = true;
                active = branch.parentActive && !branch.condition;
            } else if (line.matches("#\\s*endif")) {
                if (branches.isEmpty()) {
                    throw error(lineNumber, "Unexpected #endif");
                }
                active = branches.pop().parentActive;
            } else if (line.matches("#\\s*(?:if|ifdef|ifndef|elif|else|endif)\\b.*")) {
                throw error(lineNumber, "Unsupported version condition");
            } else if (active && !line.isEmpty() && !line.startsWith("#") && !line.startsWith("!")) {
                Matcher layerMatch = LAYER_RULE.matcher(line);
                if (layerMatch.matches()) {
                    String rhs = layerMatch.group(2).trim();
                    if (!rhs.isEmpty()) {
                        BlockRenderLayer targetLayer = parseLayer(layerMatch.group(1));
                        for (String selector : rhs.split("\\s+")) {
                            addLayerSelector(targetLayer, selector, lineNumber);
                        }
                    }
                    continue;
                }
                Matcher rule = RULE.matcher(line);
                if (!rule.matches()) {
                    if (!line.startsWith("block.")) {
                        diagnostics.add("block.properties:" + lineNumber + ": Ignoring non-block entry");
                        continue;
                    }
                    throw error(lineNumber, "Expected block.<id>=<selectors>");
                }
                String rhs = rule.group(2).trim();
                if (rhs.isEmpty()) {
                    continue;
                }
                int id = Integer.parseInt(rule.group(1));
                for (String selector : rhs.split("\\s+")) {
                    addSelector(id, selector, lineNumber);
                }
            }
        }
        if (!branches.isEmpty()) {
            diagnostics.add("Unclosed version condition at end of block.properties");
        }
        for (Map.Entry<String, List<Alias>> block : blocks.entrySet()) {
            block.setValue(Collections.unmodifiableList(block.getValue()));
        }
        for (Map.Entry<String, List<LayerAlias>> entry : layers.entrySet()) {
            entry.setValue(Collections.unmodifiableList(entry.getValue()));
        }
    }

    private static BlockRenderLayer parseLayer(String name) {
        switch (name) {
            case "solid": return BlockRenderLayer.SOLID;
            case "cutout": return BlockRenderLayer.CUTOUT;
            case "cutout_mipped": return BlockRenderLayer.CUTOUT_MIPPED;
            case "translucent": return BlockRenderLayer.TRANSLUCENT;
            default: throw new AssertionError(name);
        }
    }

    public boolean hasLayerOverrides() {
        return !layers.isEmpty();
    }

    public List<LayerAlias> layersForBlock(String registryName) {
        return layers.getOrDefault(registryName, Collections.emptyList());
    }

    public Map<IBlockState, BlockRenderLayer> resolveLayers() {
        if (layers.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<IBlockState, BlockRenderLayer> resolved = new IdentityHashMap<>();
        for (Block block : Block.REGISTRY) {
            List<LayerAlias> rules = new ArrayList<>(layersForBlock(Block.REGISTRY.getNameForObject(block).toString()));
            rules.addAll(layersForBlock(Integer.toString(Block.getIdFromBlock(block))));
            rules.sort(java.util.Comparator.comparingInt(rule -> rule.order));
            if (rules.isEmpty()) {
                continue;
            }
            for (IBlockState state : block.getBlockState().getValidStates()) {
                for (LayerAlias rule : rules) {
                    if (matches(state, rule.properties, rule.metadata)) {
                        resolved.put(state, rule.layer);
                        break;
                    }
                }
            }
        }
        return Collections.unmodifiableMap(resolved);
    }

    public List<Alias> forBlock(String registryName) {
        return blocks.getOrDefault(registryName, Collections.emptyList());
    }

    public Map<IBlockState, Integer> resolve() {
        diagnostics.clear();
        if (blocks.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<IBlockState, Integer> resolved = new IdentityHashMap<>();
        for (Block block : Block.REGISTRY) {
            List<Alias> aliases = new ArrayList<>(forBlock(Block.REGISTRY.getNameForObject(block).toString()));
            aliases.addAll(forBlock(Integer.toString(Block.getIdFromBlock(block))));
            aliases.sort(java.util.Comparator.comparingInt(alias -> alias.order));
            if (aliases.isEmpty()) {
                continue;
            }
            for (IBlockState state : block.getBlockState().getValidStates()) {
                for (Alias alias : aliases) {
                    if (matches(state, alias)) {
                        resolved.put(state, alias.id);
                        break;
                    }
                }
            }
        }
        for (Map.Entry<String, List<Alias>> entry : blocks.entrySet()) {
            for (Alias alias : entry.getValue()) {
                boolean matched = false;
                Block block = entry.getKey().matches("[0-9]+")
                        ? Block.getBlockById(Integer.parseInt(entry.getKey()))
                        : Block.REGISTRY.containsKey(new net.minecraft.util.ResourceLocation(entry.getKey()))
                        ? Block.REGISTRY.getObject(new net.minecraft.util.ResourceLocation(entry.getKey())) : null;
                if (block != null && entry.getKey().matches("[0-9]+")
                        && Block.getIdFromBlock(block) != Integer.parseInt(entry.getKey())) block = null;
                if (block != null) for (IBlockState state : block.getBlockState().getValidStates()) {
                    if (matches(state, alias)) { matched = true; break; }
                }
                if (!matched) diagnostics.add("No matching block state: " + entry.getKey() + " " + alias.properties);
            }
        }
        return Collections.unmodifiableMap(resolved);
    }

    public List<String> diagnostics() { return Collections.unmodifiableList(diagnostics); }

    private static boolean matches(IBlockState state, Alias alias) {
        return matches(state, alias.properties, alias.metadata);
    }

    private static boolean matches(IBlockState state, Map<String, List<String>> properties, int metadata) {
        if (metadata >= 0 && state.getBlock().getMetaFromState(state) != metadata) return false;
        for (Map.Entry<String, List<String>> constraint : properties.entrySet()) {
            IProperty<?> property = state.getBlock().getBlockState().getProperty(constraint.getKey());
            if (property == null || !constraint.getValue().contains(valueName(state, property))) {
                return false;
            }
        }
        return true;
    }

    private static <T extends Comparable<T>> String valueName(IBlockState state, IProperty<T> property) {
        return property.getName(state.getValue(property));
    }

    private void addSelector(int id, String selector, int lineNumber) throws IOException {
        String[] parts = selector.split(":", -1);
        if (parts[0].matches("[0-9]{1,5}")) {
            if (parts.length > 2 || parts.length == 2 && !parts[1].matches("[0-9]{1,2}")) {
                throw error(lineNumber, "Invalid numeric block selector: " + selector);
            }
            int metadata = parts.length == 2 ? Integer.parseInt(parts[1]) : -1;
            if (metadata > 15) throw error(lineNumber, "Block metadata out of range: " + selector);
            blocks.computeIfAbsent(parts[0], name -> new ArrayList<>())
                    .add(new Alias(id, Collections.emptyMap(), metadata, nextOrder++));
            return;
        }
        boolean qualified = parts.length > 1 && parts[1].indexOf('=') < 0 && !parts[1].matches("[0-9]+");
        String namespace = qualified ? parts[0] : "minecraft";
        String path = parts[qualified ? 1 : 0];
        if (!NAMESPACE.matcher(namespace).matches() || !BLOCK_PATH.matcher(path).matches()) {
            diagnostics.add("Skipped unsupported block selector: " + selector);
            return;
        }
        Map<String, List<String>> properties = new LinkedHashMap<>();
        int metadata = -1;
        for (int i = qualified ? 2 : 1; i < parts.length; i++) {
            if (parts[i].matches("[0-9]{1,2}") && i == parts.length - 1 && properties.isEmpty()) {
                metadata = Integer.parseInt(parts[i]);
                if (metadata > 15) throw error(lineNumber, "Block metadata out of range: " + selector);
                continue;
            }
            Matcher property = STATE.matcher(parts[i]);
            if (!property.matches()) {
                diagnostics.add("Skipped unsupported block state selector: " + selector);
                return;
            }
            if (properties.containsKey(property.group(1))) {
                diagnostics.add("Skipped duplicate block state property in selector: " + selector);
                return;
            }
            String[] values = property.group(2).split(",", -1);
            List<String> allowed = new ArrayList<>();
            for (String value : values) {
                if (value.isEmpty()) {
                    throw error(lineNumber, "Empty block state value: " + selector);
                }
                allowed.add(value);
            }
            properties.put(property.group(1), Collections.unmodifiableList(allowed));
        }
        blocks.computeIfAbsent(namespace + ":" + path, name -> new ArrayList<>()).add(new Alias(id, properties, metadata, nextOrder++));
    }

    private static boolean compare(String operator, int version) {
        switch (operator) {
            case ">=": return MC_VERSION >= version;
            case "<=": return MC_VERSION <= version;
            case "==": return MC_VERSION == version;
            case "!=": return MC_VERSION != version;
            case ">": return MC_VERSION > version;
            case "<": return MC_VERSION < version;
            default: throw new AssertionError(operator);
        }
    }

    private static IOException error(int line, String message) {
        return new IOException("block.properties:" + line + ": " + message);
    }

    private void addLayerSelector(BlockRenderLayer layer, String selector, int lineNumber) throws IOException {
        String[] parts = selector.split(":", -1);
        if (parts[0].matches("[0-9]{1,5}")) {
            if (parts.length > 2 || parts.length == 2 && !parts[1].matches("[0-9]{1,2}")) {
                throw error(lineNumber, "Invalid numeric block selector: " + selector);
            }
            int metadata = parts.length == 2 ? Integer.parseInt(parts[1]) : -1;
            if (metadata > 15) throw error(lineNumber, "Block metadata out of range: " + selector);
            layers.computeIfAbsent(parts[0], name -> new ArrayList<>())
                    .add(new LayerAlias(layer, Collections.emptyMap(), metadata, nextLayerOrder++));
            return;
        }
        boolean qualified = parts.length > 1 && parts[1].indexOf('=') < 0 && !parts[1].matches("[0-9]+");
        String namespace = qualified ? parts[0] : "minecraft";
        String path = parts[qualified ? 1 : 0];
        if (!NAMESPACE.matcher(namespace).matches() || !BLOCK_PATH.matcher(path).matches()) {
            diagnostics.add("Skipped unsupported block selector: " + selector);
            return;
        }
        Map<String, List<String>> properties = new LinkedHashMap<>();
        int metadata = -1;
        for (int i = qualified ? 2 : 1; i < parts.length; i++) {
            if (parts[i].matches("[0-9]{1,2}") && i == parts.length - 1 && properties.isEmpty()) {
                metadata = Integer.parseInt(parts[i]);
                if (metadata > 15) throw error(lineNumber, "Block metadata out of range: " + selector);
                continue;
            }
            Matcher property = STATE.matcher(parts[i]);
            if (!property.matches()) {
                diagnostics.add("Skipped unsupported block state selector: " + selector);
                return;
            }
            if (properties.containsKey(property.group(1))) {
                diagnostics.add("Skipped duplicate block state property in selector: " + selector);
                return;
            }
            String[] values = property.group(2).split(",", -1);
            List<String> allowed = new ArrayList<>();
            for (String value : values) {
                if (value.isEmpty()) {
                    throw error(lineNumber, "Empty block state value: " + selector);
                }
                allowed.add(value);
            }
            properties.put(property.group(1), Collections.unmodifiableList(allowed));
        }
        layers.computeIfAbsent(namespace + ":" + path, name -> new ArrayList<>())
                .add(new LayerAlias(layer, properties, metadata, nextLayerOrder++));
    }

    public static final class LayerAlias {
        public final BlockRenderLayer layer;
        public final Map<String, List<String>> properties;
        public final int metadata;
        private final int order;

        private LayerAlias(BlockRenderLayer layer, Map<String, List<String>> properties, int metadata, int order) {
            this.layer = layer;
            this.properties = Collections.unmodifiableMap(properties);
            this.metadata = metadata;
            this.order = order;
        }
    }

    public static final class Alias {
        public final int id;
        public final Map<String, List<String>> properties;

        public final int metadata;
        private final int order;

        private Alias(int id, Map<String, List<String>> properties, int metadata, int order) {
            this.id = id;
            this.properties = Collections.unmodifiableMap(properties);
            this.metadata = metadata;
            this.order = order;
        }
    }

    private static final class Branch {
        final boolean parentActive;
        final boolean condition;
        boolean sawElse;

        Branch(boolean parentActive, boolean condition) {
            this.parentActive = parentActive;
            this.condition = condition;
        }
    }
}

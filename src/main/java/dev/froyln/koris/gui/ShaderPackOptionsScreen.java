package dev.froyln.koris.gui;

import dev.froyln.koris.render.WorldPostProcess;
import dev.froyln.koris.shaderpack.PackOptions;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import org.apache.logging.log4j.LogManager;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Transactional shader pack options and profiles UI supporting subscreens,
 * sliders, profiles, reset, and pending Apply/Cancel.
 */
public final class ShaderPackOptionsScreen extends GuiScreen {
    private static final int GRID_TOP = 54;
    private static final int ROW_HEIGHT = 24;
    private static final int CELL_HEIGHT = 20;
    private static final int FOOTER_HEIGHT = 64;

    private static final int BTN_APPLY = 1000;
    private static final int BTN_RESET = 1001;
    private static final int BTN_CANCEL = 1002;
    private static final int BTN_BACK = 1003;

    private final GuiScreen parent;
    private final String packName;
    private PackOptions options;
    private final Deque<String> screenStack = new ArrayDeque<>();
    private String pendingProfile;
    private final Map<String, String> pendingOverrides = new LinkedHashMap<>();
    private int scrollRow;
    private String status;
    private boolean statusIsError;
    private SlotWidget draggingSlider;
    private final List<SlotWidget> visibleWidgets = new ArrayList<>();

    public ShaderPackOptionsScreen(GuiScreen parent, String packName, PackOptions options) {
        this.parent = parent;
        this.packName = packName;
        this.options = options == null ? PackOptions.empty() : options;
        this.screenStack.push("");
        syncPendingFromCommitted(this.options.selection);
    }

    private void syncPendingFromCommitted(PackOptions.Selection selection) {
        PackOptions.Selection sel = selection == null ? PackOptions.Selection.DEFAULT : selection;
        this.pendingProfile = sel.profile;
        this.pendingOverrides.clear();
        this.pendingOverrides.putAll(sel.overrides);
    }

    private PackOptions.Selection buildPendingSelection() {
        return new PackOptions.Selection(pendingProfile, pendingOverrides);
    }

    private boolean hasPendingChanges() {
        return !buildPendingSelection().equals(options.selection);
    }

    private String effectiveValue(String optionName) {
        String override = pendingOverrides.get(optionName);
        if (override != null) {
            return override;
        }
        if (pendingProfile != null) {
            PackOptions.ProfileDef prof = options.profiles.get(pendingProfile);
            if (prof != null && prof.values.containsKey(optionName)) {
                return prof.values.get(optionName);
            }
        }
        PackOptions.OptionDef def = options.options.get(optionName);
        return def == null ? "" : def.defaultValue;
    }

    private boolean isOptionModified(String optionName) {
        PackOptions.OptionDef def = options.options.get(optionName);
        if (def == null) return false;
        return !def.defaultValue.equals(effectiveValue(optionName));
    }

    private PackOptions.ScreenDef currentScreen() {
        String name = screenStack.peek();
        if (name == null || name.isEmpty()) {
            return options.menu.mainScreen;
        }
        PackOptions.ScreenDef sub = options.menu.subScreens.get(name);
        return sub != null ? sub : options.menu.mainScreen;
    }

    @Override
    public void initGui() {
        buttonList.clear();
        int bottomY = height - 28;
        int btnW = 86;
        int gap = 6;
        if (screenStack.size() > 1) {
            buttonList.add(new GuiButton(BTN_BACK, width / 2 - 181, bottomY, 86, 20, I18n.format("koris.options.back")));
            buttonList.add(new GuiButton(BTN_RESET, width / 2 - 89, bottomY, btnW, 20, I18n.format("koris.options.reset")));
            buttonList.add(new GuiButton(BTN_APPLY, width / 2 + 3, bottomY, btnW, 20, I18n.format("koris.packs.apply")));
            buttonList.add(new GuiButton(BTN_CANCEL, width / 2 + 95, bottomY, btnW, 20, I18n.format("gui.cancel")));
        } else {
            buttonList.add(new GuiButton(BTN_RESET, width / 2 - 135, bottomY, btnW, 20, I18n.format("koris.options.reset")));
            buttonList.add(new GuiButton(BTN_APPLY, width / 2 - 43, bottomY, btnW, 20, I18n.format("koris.packs.apply")));
            buttonList.add(new GuiButton(BTN_CANCEL, width / 2 + 49, bottomY, btnW, 20, I18n.format("gui.cancel")));
        }
        rebuildGrid();
    }

    private void rebuildGrid() {
        visibleWidgets.clear();
        PackOptions.ScreenDef screen = currentScreen();
        int cols = Math.max(1, screen.columns);
        int totalRows = (screen.elements.size() + cols - 1) / cols;
        int visibleRows = Math.max(1, (height - GRID_TOP - FOOTER_HEIGHT) / ROW_HEIGHT);
        int maxScroll = Math.max(0, totalRows - visibleRows);
        scrollRow = Math.max(0, Math.min(scrollRow, maxScroll));

        int areaW = Math.min(440, width - 32);
        int startX = (width - areaW) / 2;
        int colGap = 6;
        int cellW = Math.max(40, (areaW - (cols - 1) * colGap) / cols);

        for (int row = scrollRow; row < Math.min(totalRows, scrollRow + visibleRows); row++) {
            int y = GRID_TOP + (row - scrollRow) * ROW_HEIGHT;
            for (int col = 0; col < cols; col++) {
                int idx = row * cols + col;
                if (idx >= screen.elements.size()) {
                    break;
                }
                PackOptions.ScreenElement el = screen.elements.get(idx);
                if (el.type == PackOptions.ElementType.EMPTY) {
                    continue;
                }
                int x = startX + col * (cellW + colGap);
                visibleWidgets.add(new SlotWidget(el, x, y, cellW, CELL_HEIGHT));
            }
        }
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0) {
            scrollRow += wheel > 0 ? -1 : 1;
            rebuildGrid();
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        String screenName = screenStack.peek();
        String title = (screenName == null || screenName.isEmpty())
                ? I18n.format("koris.options.title", packName)
                : options.screenLabel(screenName);
        drawCenteredString(fontRenderer, fontRenderer.trimStringToWidth(title, width - 32), width / 2, 12, 0xFFFFFF);

        String profileText = I18n.format("koris.options.profile", pendingProfileDisplay());
        String pendingTag = hasPendingChanges() ? " *" : "";
        String subtitle = profileText + pendingTag + " | " + I18n.format("koris.packs.scope");
        drawCenteredString(fontRenderer, fontRenderer.trimStringToWidth(subtitle, width - 32), width / 2, 28, 0xC6D1D9);

        for (SlotWidget widget : visibleWidgets) {
            drawWidget(widget, mouseX, mouseY);
        }

        if (status != null) {
            List<String> lines = fontRenderer.listFormattedStringToWidth(status, width - 32);
            for (int i = 0; i < Math.min(2, lines.size()); i++) {
                drawCenteredString(fontRenderer, lines.get(i), width / 2, height - 56 + i * 10,
                        statusIsError ? 0xFFAAAA : 0xA8F0B4);
            }
        }
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    private void drawWidget(SlotWidget w, int mouseX, int mouseY) {
        boolean hovered = w.contains(mouseX, mouseY);
        int bg = hovered ? 0xFF365978 : 0xCC262A30;
        if (w.element.type == PackOptions.ElementType.INFO) {
            bg = 0x881E2126;
        }
        drawRect(w.x, w.y, w.x + w.w, w.y + w.h, bg);
        drawRect(w.x, w.y, w.x + w.w, w.y + 1, 0xFF4B5563);
        drawRect(w.x, w.y + w.h - 1, w.x + w.w, w.y + w.h, 0xFF15181C);

        String label;
        int textColor = 0xFFFFFF;
        switch (w.element.type) {
            case PROFILE:
                label = I18n.format("koris.options.profile", pendingProfileDisplay());
                textColor = 0x9AD1FF;
                break;
            case SUBSCREEN:
                label = options.screenLabel(w.element.target) + " >";
                textColor = 0xFFE6A3;
                break;
            case SLIDER: {
                String name = w.element.target;
                PackOptions.OptionDef def = options.options.get(name);
                String val = effectiveValue(name);
                if (def != null && def.allowedValues.size() > 1) {
                    int idx = Math.max(0, def.allowedValues.indexOf(val));
                    float frac = (float) idx / (def.allowedValues.size() - 1);
                    int knobX = w.x + 2 + Math.round(frac * (w.w - 10));
                    drawRect(w.x + 2, w.y + 2, knobX + 4, w.y + w.h - 2, 0x664082BC);
                    drawRect(knobX, w.y + 1, knobX + 6, w.y + w.h - 1, 0xFFD9E6F2);
                }
                String mod = isOptionModified(name) ? "* " : "";
                label = mod + options.optionLabel(name) + ": " + options.valueLabel(name, val);
                if (isOptionModified(name)) textColor = 0xB8F2C6;
                break;
            }
            case OPTION: {
                String name = w.element.target;
                String val = effectiveValue(name);
                String mod = isOptionModified(name) ? "* " : "";
                label = mod + options.optionLabel(name) + ": " + options.valueLabel(name, val);
                if (isOptionModified(name)) textColor = 0xB8F2C6;
                break;
            }
            default:
                label = options.optionLabel(w.element.target);
                textColor = 0xB0BAC4;
                break;
        }
        String trimmed = fontRenderer.trimStringToWidth(label, w.w - 10);
        drawCenteredString(fontRenderer, trimmed, w.x + w.w / 2, w.y + (w.h - 8) / 2, textColor);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        for (SlotWidget w : visibleWidgets) {
            if (!w.contains(mouseX, mouseY)) {
                continue;
            }
            status = null;
            statusIsError = false;
            switch (w.element.type) {
                case PROFILE:
                    cycleProfile(mouseButton == 1 ? -1 : 1);
                    return;
                case SUBSCREEN:
                    screenStack.push(w.element.target);
                    scrollRow = 0;
                    initGui();
                    return;
                case SLIDER:
                    if (mouseButton == 0) {
                        draggingSlider = w;
                        updateSliderFromMouse(w, mouseX);
                    } else if (mouseButton == 1) {
                        cycleOption(w.element.target, -1);
                    }
                    return;
                case OPTION:
                    if (isShiftKeyDown()) {
                        resetSingleOption(w.element.target);
                    } else {
                        cycleOption(w.element.target, mouseButton == 1 ? -1 : 1);
                    }
                    return;
                default:
                    return;
            }
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void mouseClickMove(int mouseX, int mouseY, int clickedMouseButton, long timeSinceLastClick) {
        if (draggingSlider != null && clickedMouseButton == 0) {
            updateSliderFromMouse(draggingSlider, mouseX);
            return;
        }
        super.mouseClickMove(mouseX, mouseY, clickedMouseButton, timeSinceLastClick);
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        draggingSlider = null;
        super.mouseReleased(mouseX, mouseY, state);
    }

    private void updateSliderFromMouse(SlotWidget w, int mouseX) {
        String name = w.element.target;
        PackOptions.OptionDef def = options.options.get(name);
        if (def == null || def.allowedValues.size() <= 1) {
            return;
        }
        float frac = (float) (mouseX - w.x) / Math.max(1, w.w);
        frac = Math.max(0.0f, Math.min(1.0f, frac));
        int idx = Math.round(frac * (def.allowedValues.size() - 1));
        setPendingOptionValue(name, def.allowedValues.get(idx));
    }

    private void cycleProfile(int delta) {
        List<String> names = new ArrayList<>(options.profiles.keySet());
        if (names.isEmpty()) {
            return;
        }
        int cur = pendingProfile == null ? -1 : names.indexOf(pendingProfile);
        int next = ((cur + delta) % names.size() + names.size()) % names.size();
        pendingProfile = names.get(next);
        pendingOverrides.clear();
    }

    private void cycleOption(String name, int delta) {
        PackOptions.OptionDef def = options.options.get(name);
        if (def == null) return;
        String next = def.nextValue(effectiveValue(name), delta);
        setPendingOptionValue(name, next);
    }

    private String pendingProfileDisplay() {
        String base = options.profileLabel(pendingProfile);
        if (pendingProfile != null && !pendingOverrides.isEmpty()) {
            return base + " (Custom)";
        }
        return base;
    }

    private void setPendingOptionValue(String name, String value) {
        PackOptions.Selection updated = PackOptions.applyOptionEdit(options, buildPendingSelection(), name, value);
        pendingProfile = updated.profile;
        pendingOverrides.clear();
        pendingOverrides.putAll(updated.overrides);
    }

    private void resetSingleOption(String name) {
        PackOptions.OptionDef def = options.options.get(name);
        if (def != null) {
            setPendingOptionValue(name, def.defaultValue);
        }
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            if (screenStack.size() > 1) {
                screenStack.pop();
                scrollRow = 0;
                initGui();
            } else {
                mc.displayGuiScreen(parent);
            }
            return;
        }
        if (keyCode == Keyboard.KEY_PRIOR || keyCode == Keyboard.KEY_UP) {
            scrollRow--;
            rebuildGrid();
            return;
        }
        if (keyCode == Keyboard.KEY_NEXT || keyCode == Keyboard.KEY_DOWN) {
            scrollRow++;
            rebuildGrid();
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == BTN_BACK) {
            if (screenStack.size() > 1) {
                screenStack.pop();
                scrollRow = 0;
                initGui();
            }
        } else if (button.id == BTN_RESET) {
            pendingProfile = null;
            pendingOverrides.clear();
            status = I18n.format("koris.options.resetPending");
            statusIsError = false;
        } else if (button.id == BTN_APPLY) {
            applyPending();
        } else if (button.id == BTN_CANCEL) {
            mc.displayGuiScreen(parent);
        }
    }

    private void applyPending() {
        try {
            PackOptions.Selection candidate = buildPendingSelection();
            WorldPostProcess.applyOptions(mc, packName, candidate);
            PackOptions refreshed = WorldPostProcess.activeOptions(mc);
            if (refreshed != null) {
                this.options = refreshed;
                syncPendingFromCommitted(refreshed.selection);
            }
            status = I18n.format("koris.options.applied");
            statusIsError = false;
        } catch (IOException | IllegalStateException | IllegalArgumentException e) {
            LogManager.getLogger("Koris").warn("Shader pack options apply failed", e);
            String detail = e.getMessage();
            status = I18n.format("koris.packs.error",
                    detail == null ? e.getClass().getSimpleName() : detail.replaceAll("\\s+", " ").trim());
            statusIsError = true;
        }
    }

    private static final class SlotWidget {
        final PackOptions.ScreenElement element;
        final int x;
        final int y;
        final int w;
        final int h;

        SlotWidget(PackOptions.ScreenElement element, int x, int y, int w, int h) {
            this.element = element;
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }

        boolean contains(int mx, int my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }
}

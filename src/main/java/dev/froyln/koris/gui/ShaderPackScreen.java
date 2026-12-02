package dev.froyln.koris.gui;

import dev.froyln.koris.render.WorldPostProcess;
import dev.froyln.koris.shaderpack.FinalPack;
import dev.froyln.koris.shaderpack.PackOptions;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import org.apache.logging.log4j.LogManager;
import org.lwjgl.input.Keyboard;

import java.awt.Desktop;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class ShaderPackScreen extends GuiScreen {
    private static final int LIST_TOP = 64;
    private static final int ROW_HEIGHT = 19;

    private final GuiScreen parent;
    private List<String> packs = Collections.emptyList();
    private String active;
    private String error;
    private int selection;
    private int first;
    private int rows;
    private boolean openingFolder;
    private GuiButton optionsButton;

    public ShaderPackScreen(GuiScreen parent) {
        this.parent = parent;
    }

    @Override
    public void initGui() {
        String previous = selection == 0 || selection > packs.size() ? null : packs.get(selection - 1);
        boolean firstOpen = rows == 0;
        active = WorldPostProcess.activePack(mc);
        try {
            packs = FinalPack.discover(WorldPostProcess.packDirectory(mc));
        } catch (IOException e) {
            packs = Collections.emptyList();
            report(e);
        }

        rows = Math.max(1, (height - LIST_TOP - 90) / ROW_HEIGHT);
        GuiButton folder = new GuiButton(2, width / 2 - 134, height - 52, 130, 20,
                I18n.format("koris.packs.openFolder"));
        folder.enabled = !openingFolder;
        buttonList.add(folder);
        optionsButton = new GuiButton(3, width / 2 + 4, height - 52, 130, 20,
                I18n.format("koris.packs.options"));
        buttonList.add(optionsButton);
        buttonList.add(new GuiButton(0, width / 2 - 134, height - 28, 130, 20, I18n.format("koris.packs.apply")));
        buttonList.add(new GuiButton(1, width / 2 + 4, height - 28, 130, 20, I18n.format("gui.cancel")));
        select(packs.indexOf(firstOpen ? active : previous) + 1);
        updateOptionsButton();
    }

    private void updateOptionsButton() {
        if (optionsButton != null) {
            optionsButton.enabled = active != null && WorldPostProcess.activeOptions(mc) != null;
        }
    }

    private void select(int index) {
        selection = Math.max(0, Math.min(index, packs.size()));
        first = Math.min(first, Math.max(0, packs.size() + 1 - rows));
        if (selection < first) {
            first = selection;
        } else if (selection >= first + rows) {
            first = selection - rows + 1;
        }
    }

    private String name(int index) {
        return index == 0 ? I18n.format("koris.packs.off") : packs.get(index - 1);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        drawCenteredString(fontRenderer, I18n.format("koris.packs.title"), width / 2, 12, 0xFFFFFF);
        String activeLabel = I18n.format("koris.packs.active", active == null ? name(0) : active);
        drawCenteredString(fontRenderer, fontRenderer.trimStringToWidth(activeLabel, width - 32),
                width / 2, 27, 0xC6D1D9);
        String scopeLabel = I18n.format("koris.packs.scope");
        drawCenteredString(fontRenderer, fontRenderer.trimStringToWidth(scopeLabel, width - 32),
                width / 2, 41, 0x99A6B2);

        for (int index = first; index <= packs.size() && index < first + rows; index++) {
            int y = LIST_TOP + (index - first) * ROW_HEIGHT;
            int color = index == selection ? 0xFF305573 : 0xAA22252A;
            drawRect(16, y, width - 16, y + ROW_HEIGHT - 2, color);
            drawString(fontRenderer, fontRenderer.trimStringToWidth(name(index), width - 48),
                    24, y + 5, 0xFFFFFF);
        }

        String status = error == null
                ? I18n.format("koris.packs.navigation", selection + 1, packs.size() + 1) : error;
        List<String> lines = fontRenderer.listFormattedStringToWidth(status, width - 32);
        for (int i = 0; i < Math.min(2, lines.size()); i++) {
            drawCenteredString(fontRenderer, lines.get(i), width / 2, height - 82 + i * 10,
                    error == null ? 0xC6D1D9 : 0xFFAAAA);
        }
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        if (mouseButton == 0 && mouseX >= 16 && mouseX < width - 16 && mouseY >= LIST_TOP) {
            int row = (mouseY - LIST_TOP) / ROW_HEIGHT;
            if (row < rows && first + row <= packs.size()) {
                select(first + row);
                error = null;
                return;
            }
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        switch (keyCode) {
            case Keyboard.KEY_UP:
                select(selection - 1);
                error = null;
                break;
            case Keyboard.KEY_DOWN:
                select(selection + 1);
                error = null;
                break;
            case Keyboard.KEY_RETURN:
            case Keyboard.KEY_NUMPADENTER:
                apply();
                break;
            case Keyboard.KEY_ESCAPE:
                mc.displayGuiScreen(parent);
                break;
            default:
                super.keyTyped(typedChar, keyCode);
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == 0) {
            apply();
        } else if (button.id == 2) {
            openFolder(button);
        } else if (button.id == 3) {
            openOptions();
        } else {
            mc.displayGuiScreen(parent);
        }
    }

    private void openOptions() {
        PackOptions opts = WorldPostProcess.activeOptions(mc);
        if (active != null && opts != null) {
            mc.displayGuiScreen(new ShaderPackOptionsScreen(this, active, opts));
        }
    }

    private void openFolder(GuiButton button) {
        Path directory = WorldPostProcess.packDirectory(mc);
        openingFolder = true;
        button.enabled = false;
        error = null;
        Thread worker = new Thread(() -> {
            Exception failure = null;
            try {
                Files.createDirectories(directory);
                String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
                if (os.contains("linux") || os.contains("unix")) {
                    Process process = new ProcessBuilder("xdg-open", directory.toAbsolutePath().toString())
                            .redirectOutput(ProcessBuilder.Redirect.INHERIT)
                            .redirectError(ProcessBuilder.Redirect.INHERIT).start();
                    int exitCode = process.waitFor();
                    if (exitCode != 0) {
                        throw new IOException("Folder opener exited with code " + exitCode);
                    }
                } else {
                    Desktop.getDesktop().open(directory.toFile());
                }
            } catch (Exception e) {
                failure = e;
            }
            Exception result = failure;
            mc.addScheduledTask(() -> {
                openingFolder = false;
                for (GuiButton current : buttonList) {
                    if (current.id == 2) current.enabled = true;
                }
                if (result != null) report(result);
            });
        }, "Koris folder opener");
        worker.setDaemon(true);
        worker.start();
    }

    private void apply() {
        try {
            WorldPostProcess.apply(mc, selection == 0 ? null : packs.get(selection - 1));
            mc.displayGuiScreen(parent);
        } catch (IOException | IllegalStateException | IllegalArgumentException e) {
            report(e);
        }
    }

    private void report(Exception e) {
        LogManager.getLogger("Koris").warn("Shader pack selection failed", e);
        String detail = e.getMessage();
        error = I18n.format("koris.packs.error",
                detail == null ? e.getClass().getSimpleName() : detail.replaceAll("\\s+", " ").trim());
    }
}

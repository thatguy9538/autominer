package com.example.macrohub;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.option.KeybindsScreen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * The Macro Hub panel: categories on the left, the category's macros in the middle, and the
 * selected macro on the right: what it does, live status, Start/Stop, its toggle key, its own full
 * settings screen if it has one, and every setting (scroll with the mouse wheel).
 */
public class HubScreen extends Screen {

    private static String category = Hub.CATEGORIES.get(0);
    private static Macro selected = null;
    private static int scroll = 0, listScroll = 0;
    private int listRows = 1, listTotal = 0;

    private final Screen parent;
    private final List<Label> labels = new ArrayList<>();
    private int ticks = 0, rowsVisible = 0, rowsTotal = 0;
    private String runningSnapshot = "";

    private record Label(int x, int y, Supplier<String> text, int color, int maxW) {
    }

    private static final int ROW = 22;

    public HubScreen(Screen parent) {
        super(Text.literal("Macro Hub"));
        this.parent = parent;
    }

    private List<Macro> inCategory() {
        List<Macro> out = new ArrayList<>();
        for (Macro m : Hub.MACROS) if (m.category.equals(category)) out.add(m);
        return out;
    }

    @Override
    protected void init() {
        labels.clear();
        int top = 34;
        int catX = 8, catW = 86;
        int listX = catX + catW + 6, listW = 132;
        int panelX = listX + listW + 8, panelW = Math.max(160, width - panelX - 8);

        // categories
        int y = top;
        for (String cat : Hub.CATEGORIES) {
            boolean on = cat.equals(category);
            long running = Hub.MACROS.stream().filter(m -> m.category.equals(cat) && m.running()).count();
            Text t = Text.literal((on ? "▶ " : "") + cat + (running > 0 ? " ●" : "")).formatted(on ? Formatting.LIGHT_PURPLE : Formatting.WHITE);
            addDrawableChild(ButtonWidget.builder(t, b -> {
                category = cat;
                listScroll = 0;
                List<Macro> l = inCategory();
                selected = l.isEmpty() ? null : l.get(0);
                scroll = 0;
                clearAndInit();
            }).dimensions(catX, y, catW, 20).build());
            y += 24;
        }

        // macros in the category
        List<Macro> list = inCategory();
        if (selected == null || !selected.category.equals(category)) selected = list.isEmpty() ? null : list.get(0);
        y = top;
        listRows = Math.max(1, (height - 34 - top) / 22);
        listTotal = list.size();
        listScroll = Math.max(0, Math.min(listScroll, listTotal - listRows));
        for (int k = listScroll; k < list.size() && k < listScroll + listRows; k++) {
            Macro m = list.get(k);
            boolean on = m == selected;
            Text t = Text.literal(m.running() ? "\u25CF " : "\u25CB ").formatted(m.running() ? Formatting.GREEN : Formatting.DARK_GRAY)
                    .append(Text.literal(m.name).formatted(on ? Formatting.LIGHT_PURPLE : Formatting.WHITE));
            addDrawableChild(ButtonWidget.builder(t, b -> {
                selected = m;
                scroll = 0;
                clearAndInit();
            }).dimensions(listX, y, listW, 20).tooltip(Tooltip.of(Text.literal(m.description))).build());
            y += 22;
        }

        // bottom bar
        int by = height - 26;
        addDrawableChild(ButtonWidget.builder(Text.literal("Hub HUD: " + (Hub.hud ? "on" : "off")), b -> {
            Hub.hud = !Hub.hud;
            HubConfig.save();
            clearAndInit();
        }).dimensions(catX, by, catW, 20).build());
        int[] speeds = {25, 40, 50, 60, 75, 100, 125, 150, 200};
        int camX = listX + listW + 8, camW = Math.max(100, Math.min(150, width - camX - 8 - 80 - 6));
        addDrawableChild(ButtonWidget.builder(Text.literal("Camera speed: " + Hub.cameraSpeed + "%"), b -> {
            int next = speeds[0];
            for (int sp : speeds) if (sp > Hub.cameraSpeed) {
                next = sp;
                break;
            }
            Hub.cameraSpeed = next;
            HubConfig.save();
            clearAndInit();
        }).dimensions(camX, by - 24, camW, 20)
                .tooltip(Tooltip.of(Text.literal("How fast every macro turns your camera. Click to cycle 25% - 200%."))).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Camera failsafe: " + (Hub.cameraFailsafe ? "on" : "off")), b -> {
            Hub.cameraFailsafe = !Hub.cameraFailsafe;
            HubConfig.save();
            clearAndInit();
        }).dimensions(listX + listW + 8, by, Math.max(100, Math.min(150, width - (listX + listW + 8) - 8 - 80 - 6)), 20)
                .tooltip(Tooltip.of(Text.literal("Stop macros when something other than the bot turns your camera (you moving the mouse, or a staff check). "
                        + "Turn off if it stops for no reason."))).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Stop all").formatted(Formatting.RED), b -> {
            Hub.stopAll(client);
            clearAndInit();
        }).dimensions(listX, by, listW, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Done"), b -> close())
                .dimensions(width - 8 - 80, by, 80, 20).build());

        if (selected == null) return;
        Macro m = selected;

        // header: description (drawn in render), status, buttons
        int py = top;
        List<OrderedText> desc = textRenderer.wrapLines(Text.literal(m.description), panelW);
        int descLines = Math.min(desc.size(), 4);
        py += 14 + descLines * 10 + 4;
        if (m.startable()) labels.add(new Label(panelX, py, () -> "Status: " + m.status(), 0xFFB0FFB0, panelW));
        py += 14;

        int bw = (panelW - 8) / 3;
        int bx = panelX;
        if (m.startable()) {
            addDrawableChild(ButtonWidget.builder(m.running() ? Text.literal("Stop").formatted(Formatting.RED) : Text.literal("Start").formatted(Formatting.GREEN), b -> {
                Hub.toggle(client, m);
                clearAndInit();
            }).dimensions(bx, py, bw, 20).build());
            bx += bw + 4;
            Text keyText = m.key == null ? Text.literal("-") : m.key.getBoundKeyLocalizedText();
            addDrawableChild(ButtonWidget.builder(Text.literal("Key: ").append(keyText), b -> client.setScreen(new KeybindsScreen(this, client.options)))
                    .dimensions(bx, py, bw, 20).tooltip(Tooltip.of(Text.literal("Set its on/off key in Controls (Macro Hub section)"))).build());
            bx += bw + 4;
        }
        if (m.ownScreen(this) != null) {
            addDrawableChild(ButtonWidget.builder(Text.literal("Full settings..."), b -> client.setScreen(m.ownScreen(this)))
                    .dimensions(bx, py, bw, 20).build());
        }
        py += 28;

        // settings rows
        List<Setting> settings = m.settings();
        rowsTotal = settings.size();
        rowsVisible = Math.max(1, (by - 40 - py) / ROW);
        scroll = Math.max(0, Math.min(scroll, rowsTotal - rowsVisible));
        int ctrlW = Math.min(130, panelW / 2);
        int ctrlX = panelX + panelW - ctrlW;
        for (int i = 0; i < rowsVisible && scroll + i < settings.size(); i++) {
            Setting s = settings.get(scroll + i);
            int ry = py + i * ROW;
            Tooltip tip = s.tip.isEmpty() ? null : Tooltip.of(Text.literal(s.tip));
            if (s instanceof Setting.Info info) {
                labels.add(new Label(panelX, ry + 6, info.text, 0xFFA0A0A0, panelW));
                continue;
            }
            if (s instanceof Setting.Action a) {
                addDrawableChild(ButtonWidget.builder(Text.literal(a.name), b -> {
                    a.run.run();
                    m.save();
                    if (client.currentScreen == this) clearAndInit();
                }).dimensions(panelX, ry, panelW, 20).tooltip(tip).build());
                continue;
            }
            labels.add(new Label(panelX, ry + 6, () -> s.name, 0xFFFFFFFF, panelW - ctrlW - 6));
            if (s instanceof Setting.Text tx) {
                net.minecraft.client.gui.widget.TextFieldWidget f = new net.minecraft.client.gui.widget.TextFieldWidget(textRenderer, ctrlX, ry + 1, ctrlW, 18, Text.literal(s.name));
                f.setMaxLength(256);
                f.setText(tx.get.get());
                f.setChangedListener(v -> {
                    tx.set.accept(v);
                    m.save();
                });
                if (tip != null) f.setTooltip(tip);
                addDrawableChild(f);
            } else if (s instanceof Setting.Toggle t) {
                boolean v = t.get.getAsBoolean();
                addDrawableChild(ButtonWidget.builder(v ? Text.literal("ON").formatted(Formatting.GREEN) : Text.literal("OFF").formatted(Formatting.RED), b -> {
                    t.set.accept(!t.get.getAsBoolean());
                    m.save();
                    clearAndInit();
                }).dimensions(ctrlX, ry, ctrlW, 20).tooltip(tip).build());
            } else if (s instanceof Setting.Choice c) {
                addDrawableChild(ButtonWidget.builder(Text.literal(c.get.get()).formatted(Formatting.AQUA), b -> {
                    int idx = c.options.indexOf(c.get.get());
                    c.set.accept(c.options.get((idx + 1) % c.options.size()));
                    m.save();
                    clearAndInit();
                }).dimensions(ctrlX, ry, ctrlW, 20).tooltip(tip).build());
            } else if (s instanceof Setting.Number n) {
                addDrawableChild(ButtonWidget.builder(Text.literal("-"), b -> {
                    n.set.accept(Math.max(n.min, n.get.getAsInt() - n.step));
                    m.save();
                    clearAndInit();
                }).dimensions(ctrlX, ry, 20, 20).tooltip(tip).build());
                addDrawableChild(ButtonWidget.builder(Text.literal("+"), b -> {
                    n.set.accept(Math.min(n.max, n.get.getAsInt() + n.step));
                    m.save();
                    clearAndInit();
                }).dimensions(ctrlX + ctrlW - 20, ry, 20, 20).tooltip(tip).build());
                int mid = ctrlX + ctrlW / 2;
                labels.add(new Label(-mid, ry + 6, () -> n.get.getAsInt() + n.unit, 0xFFFFE080, ctrlW - 44));   // negative x = centered
            }
        }
        runningSnapshot = snapshot();
    }

    private String snapshot() {
        StringBuilder b = new StringBuilder();
        for (Macro m : Hub.MACROS) b.append(m.running() ? '1' : '0');
        return b.toString();
    }

    @Override
    public void tick() {
        if (++ticks % 10 == 0 && !snapshot().equals(runningSnapshot)) clearAndInit();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double h, double v) {
        int listX = 8 + 86 + 6;
        if (mouseX >= listX && mouseX < listX + 132 && listTotal > listRows) {
            listScroll = Math.max(0, Math.min(listTotal - listRows, listScroll - (int) Math.signum(v)));
            clearAndInit();
            return true;
        }
        if (rowsTotal > rowsVisible) {
            scroll = Math.max(0, Math.min(rowsTotal - rowsVisible, scroll - (int) Math.signum(v)));
            clearAndInit();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, h, v);
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        ctx.drawCenteredTextWithShadow(textRenderer, Text.literal("Macro Hub").formatted(Formatting.LIGHT_PURPLE, Formatting.BOLD), width / 2, 8, 0xFFFFFFFF);
        ctx.drawCenteredTextWithShadow(textRenderer, Text.literal("Right Shift or /macrohub to open • one macro runs at a time • use at your own risk")
                .formatted(Formatting.DARK_GRAY), width / 2, 20, 0xFFFFFFFF);
        int catX = 8, catW = 86, listX = catX + catW + 6, listW = 132, panelX = listX + listW + 8;
        int panelW = Math.max(160, width - panelX - 8);
        if (selected != null) {
            ctx.drawTextWithShadow(textRenderer, Text.literal(selected.name).formatted(Formatting.BOLD), panelX, 36, 0xFFFFFFFF);
            List<OrderedText> desc = textRenderer.wrapLines(Text.literal(selected.description), panelW);
            for (int i = 0; i < Math.min(desc.size(), 4); i++) ctx.drawTextWithShadow(textRenderer, desc.get(i), panelX, 50 + i * 10, 0xFFC8C8C8);
            if (rowsTotal > rowsVisible) {
                ctx.drawTextWithShadow(textRenderer, "scroll for more (" + (scroll + 1) + "-" + Math.min(rowsTotal, scroll + rowsVisible) + "/" + rowsTotal + ")",
                        panelX, height - 64, 0xFF808080);
            }
        } else {
            ctx.drawTextWithShadow(textRenderer, "Nothing in this category yet.", panelX, 40, 0xFFA0A0A0);
        }
        for (Label l : labels) {
            String s = l.text.get();
            if (l.x < 0) ctx.drawCenteredTextWithShadow(textRenderer, s, -l.x, l.y, l.color);
            else ctx.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(s, Math.max(40, l.maxW)), l.x, l.y, l.color);
        }
    }

    @Override
    public void renderBackground(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.renderBackground(ctx, mouseX, mouseY, delta);
        int panelX = 8 + 86 + 6 + 132 + 8;
        int panelW = Math.max(160, width - panelX - 8);
        if (selected != null) ctx.fill(panelX - 4, 30, panelX + panelW + 4, height - 32, 0x60000000);
    }

    @Override
    public void close() {
        client.setScreen(parent);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}

package com.example.macrohub;

import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.option.KeybindsScreen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The Macro Hub panel, styled after V5's GUI (dark warm window, icon rail on the left, module
 * cards with switches, sliders and pill buttons, V5's accent colour). Categories on the rail,
 * the category's macros as cards, the selected macro's settings on the right; the gear at the
 * bottom of the rail holds the hub's own settings. Search box at the top searches every macro.
 */
public class HubScreen extends Screen {

    // ---- V5 theme (gui/Utils.js THEME)
    static final int BG_OVERLAY = 0xD60B0A0A, BG_WINDOW = 0xFF12100E, BG_COMPONENT = 0xFF17130F, BG_ELEVATED = 0xFF1F1A18,
            BG_INSET = 0xFF3D3330, HOVER = 0xFF261F1D, ACCENT = 0xFFE6C4BA, ACCENT_DIM = 0x26E6C4BA, TEXT = 0xFFFFFFFF,
            TEXT_MUTED = 0xFFAAA09D, SWITCH_OFF = 0xFF575252, GREEN = 0xFF10B981;

    private static final String[] ICONS = {"\u2694", "\u26CF", "\u273F", "\u2663", "\u2248", "\u2726", "\u2630"};
    private static final String SETTINGS = "__settings";

    private static String category = Hub.CATEGORIES.get(0);
    private static Macro selected = null;
    private static int listScroll = 0, setScroll = 0;
    private static String search = "";

    private final Screen parent;
    private final List<Hit> hits = new ArrayList<>();
    private final long openedAt;
    private int wx, wy, ww, wh, listX, listW, setX, setW, top;
    private Setting.Number dragging = null;
    private int dragX, dragW;
    private String tooltip = null;
    private TextFieldWidget searchBox;
    private String snapshot = "";

    private record Hit(int x, int y, int w, int h, Runnable left, Runnable right) {
        boolean in(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    public HubScreen(Screen parent) {
        super(Text.literal("Macro Hub"));
        this.parent = parent;
        this.openedAt = System.currentTimeMillis();
    }

    // ================================================================ data

    private boolean settingsPage() {
        return SETTINGS.equals(category) && search.isBlank();
    }

    private List<Macro> visibleMacros() {
        List<Macro> out = new ArrayList<>();
        String q = search.trim().toLowerCase(Locale.ROOT);
        for (Macro m : Hub.MACROS) {
            if (q.isEmpty() ? m.category.equals(category) : (m.name + " " + m.description).toLowerCase(Locale.ROOT).contains(q)) out.add(m);
        }
        return out;
    }

    /** The hub's own settings, shown when the gear is selected. */
    private static List<Setting> hubSettings() {
        List<Setting> s = new ArrayList<>();
        s.add(new Setting.Toggle("Running macros HUD", "List running macros in the top right", () -> Hub.hud, v -> Hub.hud = v));
        s.add(new Setting.Number("Camera speed", "How fast every macro turns your camera", 25, 200, 5, "%", () -> Hub.cameraSpeed, v -> Hub.cameraSpeed = v));
        s.add(new Setting.Toggle("Camera failsafe", "Stop macros when something other than the bot turns your camera", () -> Hub.cameraFailsafe,
                v -> Hub.cameraFailsafe = v));
        s.add(new Setting.Toggle("Auto refuel drill", "When the drill runs dry while mining, refuel it via Jotraeline Greatforge on your Abiphone", () -> Hub.autoRefuel,
                v -> Hub.autoRefuel = v));
        s.add(new Setting.Action("Refuel drill now", "Test it: refuels your drill with your Abiphone", DrillRefuel::start));
        s.add(new Setting.Info(() -> WaypointerBridge.available() ? "Waypointer: connected - import/show routes in each route's settings"
                : "Waypointer: not installed"));
        s.add(new Setting.Action("Stop all macros", "", () -> Hub.stopAll(net.minecraft.client.MinecraftClient.getInstance())));
        s.add(new Setting.Action("Key binds...", "Open key binds (Macro Hub section)", () -> {
            net.minecraft.client.MinecraftClient c = net.minecraft.client.MinecraftClient.getInstance();
            c.setScreen(new KeybindsScreen(c.currentScreen, c.options));
        }));
        return s;
    }

    private List<Setting> currentSettings() {
        if (settingsPage()) return hubSettings();
        return selected == null ? List.of() : selected.settings();
    }

    private void saveCurrent() {
        if (settingsPage() || selected == null) HubConfig.save();
        else selected.save();
    }

    // ================================================================ layout

    private int headerBottom() {
        if (settingsPage()) return top + 22;
        if (selected == null) return top;
        return top + 18 + descLines(selected) * 10 + 14 + 24;
    }

    private int descLines(Macro m) {
        return Math.min(3, textRenderer.wrapLines(Text.literal(m.description), setW - 12).size());
    }

    private int buttonsY() {
        return top + 18 + descLines(selected) * 10 + 14;
    }

    @Override
    protected void init() {
        hits.clear();
        ww = Math.min(width - 24, 600);
        wh = Math.min(height - 24, 340);
        wx = (width - ww) / 2;
        wy = (height - wh) / 2;
        int rail = 40;
        top = wy + 30;
        listX = wx + rail + 8;
        listW = Math.min(180, (ww - rail - 24) / 2 - 10);
        setX = listX + listW + 10;
        setW = wx + ww - 8 - setX;

        // search box (top bar, right)
        int sbX = wx + ww - 8 - 150;
        searchBox = new TextFieldWidget(textRenderer, sbX + 16, wy + 10, 130, 10, Text.literal("Search"));
        searchBox.setDrawsBackground(false);
        searchBox.setMaxLength(40);
        searchBox.setText(search);
        searchBox.setPlaceholder(Text.literal("Search macros...").withColor(TEXT_MUTED));
        searchBox.setChangedListener(v -> {
            search = v;
            listScroll = 0;
            clearAndInit();
            setFocused(searchBox);
            searchBox.setFocused(true);
        });
        addDrawableChild(searchBox);

        // rail: categories + gear
        int y = wy + 34;
        for (String cat : Hub.CATEGORIES) {
            hits.add(new Hit(wx + 6, y, 28, 28, () -> {
                category = cat;
                search = "";
                listScroll = setScroll = 0;
                List<Macro> l = visibleMacros();
                selected = l.isEmpty() ? null : l.get(0);
                clearAndInit();
            }, null));
            y += 34;
        }
        hits.add(new Hit(wx + 6, wy + wh - 36, 28, 28, () -> {
            category = SETTINGS;
            search = "";
            setScroll = 0;
            clearAndInit();
        }, null));

        // macro cards
        if (!settingsPage()) {
            List<Macro> list = visibleMacros();
            if (selected == null || !list.contains(selected)) selected = list.isEmpty() ? null : list.get(0);
            int rows = Math.max(1, (wy + wh - 8 - top) / 34);
            listScroll = Math.max(0, Math.min(listScroll, list.size() - rows));
            y = top;
            for (int k = listScroll; k < list.size() && k < listScroll + rows; k++) {
                Macro m = list.get(k);
                if (m.startable()) {
                    hits.add(new Hit(listX + listW - 30, y + 9, 24, 12, () -> {
                        Hub.toggle(client, m);
                        clearAndInit();
                    }, null));
                }
                hits.add(new Hit(listX, y, listW, 30, () -> {
                    if (selected != m) setScroll = 0;
                    selected = m;
                    clearAndInit();
                }, null));
                y += 34;
            }
        }

        // header buttons of the selected macro
        if (!settingsPage() && selected != null) {
            Macro m = selected;
            int by = buttonsY();
            int bx = setX + 6;
            if (m.startable()) {
                hits.add(new Hit(bx, by, 52, 16, () -> {
                    Hub.toggle(client, m);
                    clearAndInit();
                }, null));
                bx += 56;
                hits.add(new Hit(bx, by, 90, 16, () -> client.setScreen(new KeybindsScreen(this, client.options)), null));
                bx += 94;
            }
            if (m.ownScreen(this) != null) hits.add(new Hit(bx, by, 80, 16, () -> client.setScreen(m.ownScreen(this)), null));
        }

        // settings rows (text boxes are real widgets; the rest is drawn)
        if (settingsPage() || selected != null) {
            int rowsTop = headerBottom();
            List<Setting> settings = currentSettings();
            int rows = Math.max(1, (wy + wh - 8 - rowsTop) / 22);
            setScroll = Math.max(0, Math.min(setScroll, settings.size() - rows));
            int ctrlW = Math.min(120, setW / 2);
            int ctrlX = setX + setW - 8 - ctrlW;
            for (int k = setScroll; k < settings.size() && k < setScroll + rows; k++) {
                Setting s = settings.get(k);
                int ry = rowsTop + (k - setScroll) * 22;
                if (s instanceof Setting.Text tx) {
                    TextFieldWidget f = new TextFieldWidget(textRenderer, ctrlX + 4, ry + 7, ctrlW - 8, 10, Text.literal(s.name));
                    f.setDrawsBackground(false);
                    f.setMaxLength(256);
                    f.setText(tx.get.get());
                    f.setChangedListener(v -> {
                        tx.set.accept(v);
                        saveCurrent();
                    });
                    addDrawableChild(f);
                } else if (s instanceof Setting.Toggle t) {
                    hits.add(new Hit(ctrlX + ctrlW - 26, ry + 5, 26, 12, () -> {
                        t.set.accept(!t.get.getAsBoolean());
                        saveCurrent();
                    }, null));
                } else if (s instanceof Setting.Choice c) {
                    hits.add(new Hit(ctrlX, ry + 2, ctrlW, 18, () -> cycle(c, 1), () -> cycle(c, -1)));
                } else if (s instanceof Setting.Number n) {
                    int sx = ctrlX, sw = ctrlW;
                    hits.add(new Hit(sx - 4, ry + 3, sw + 8, 16, () -> {
                        dragging = n;
                        dragX = sx;
                        dragW = sw;
                    }, () -> step(n, -1)));
                } else if (s instanceof Setting.Action a) {
                    hits.add(new Hit(setX + 6, ry + 2, setW - 12, 18, () -> {
                        a.run.run();
                        saveCurrent();
                        if (client.currentScreen == this) clearAndInit();
                    }, null));
                }
            }
        }
    }

    private void cycle(Setting.Choice c, int dir) {
        int idx = c.options.indexOf(c.get.get());
        c.set.accept(c.options.get(Math.floorMod(idx + dir, c.options.size())));
        saveCurrent();
    }

    private void step(Setting.Number n, int dir) {
        n.set.accept(Math.max(n.min, Math.min(n.max, n.get.getAsInt() + dir * n.step)));
        saveCurrent();
    }

    private void setFromMouse(double mx) {
        if (dragging == null) return;
        double f = Math.max(0, Math.min(1, (mx - dragX) / (double) dragW));
        int range = dragging.max - dragging.min;
        int v = dragging.min + (int) Math.round(f * range / dragging.step) * dragging.step;
        dragging.set.accept(Math.max(dragging.min, Math.min(dragging.max, v)));
    }

    // ================================================================ input

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        double mx = click.x(), my = click.y();
        for (Hit h : new ArrayList<>(hits)) {
            if (!h.in(mx, my)) continue;
            if (click.button() == GLFW.GLFW_MOUSE_BUTTON_RIGHT && h.right() != null) {
                h.right().run();
                return true;
            }
            if (click.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT && h.left() != null) {
                h.left().run();
                if (dragging != null) setFromMouse(mx);
                return true;
            }
        }
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean mouseDragged(Click click, double dx, double dy) {
        if (dragging != null) {
            setFromMouse(click.x());
            return true;
        }
        return super.mouseDragged(click, dx, dy);
    }

    @Override
    public boolean mouseReleased(Click click) {
        if (dragging != null) {
            dragging = null;
            saveCurrent();
            return true;
        }
        return super.mouseReleased(click);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double h, double v) {
        int d = -(int) Math.signum(v);
        if (mx >= listX && mx < listX + listW && !settingsPage()) listScroll = Math.max(0, listScroll + d);
        else if (mx >= setX) setScroll = Math.max(0, setScroll + d);
        else return super.mouseScrolled(mx, my, h, v);
        clearAndInit();
        return true;
    }

    @Override
    public void tick() {
        StringBuilder b = new StringBuilder();
        for (Macro m : Hub.MACROS) b.append(m.running() ? '1' : '0');
        if (!b.toString().equals(snapshot)) {
            boolean first = snapshot.isEmpty();
            snapshot = b.toString();
            if (!first && dragging == null && !(getFocused() instanceof TextFieldWidget)) clearAndInit();
        }
    }

    // ================================================================ drawing

    static void rounded(DrawContext ctx, int x, int y, int w, int h, int r, int color) {
        r = Math.min(r, Math.min(w, h) / 2);
        if (w <= 0 || h <= 0) return;
        if (r <= 0) {
            ctx.fill(x, y, x + w, y + h, color);
            return;
        }
        ctx.fill(x, y + r, x + w, y + h - r, color);
        for (int i = 0; i < r; i++) {
            double dy = r - i - 0.5;
            int inset = (int) Math.round(r - Math.sqrt(Math.max(0, r * r - dy * dy)));
            ctx.fill(x + inset, y + i, x + w - inset, y + i + 1, color);
            ctx.fill(x + inset, y + h - 1 - i, x + w - inset, y + h - i, color);
        }
    }

    private void toggleSwitch(DrawContext ctx, int x, int y, boolean on, boolean hover) {
        rounded(ctx, x, y, 24, 12, 6, on ? ACCENT : SWITCH_OFF);
        if (hover) rounded(ctx, x, y, 24, 12, 6, 0x22FFFFFF);
        rounded(ctx, on ? x + 13 : x + 1, y + 1, 10, 10, 5, on ? BG_WINDOW : TEXT);
    }

    private void pill(DrawContext ctx, int x, int y, int w, int h, String label, boolean hover, boolean accent) {
        rounded(ctx, x, y, w, h, 4, accent ? (hover ? 0xFFF0D6CE : ACCENT) : (hover ? HOVER : BG_ELEVATED));
        String t = textRenderer.trimToWidth(label, w - 6);
        ctx.drawText(textRenderer, t, x + (w - textRenderer.getWidth(t)) / 2, y + (h - 8) / 2, accent ? BG_WINDOW : TEXT, false);
    }

    private static boolean in(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    @Override
    public void renderBackground(DrawContext ctx, int mouseX, int mouseY, float delta) {
        ctx.fill(0, 0, width, height, BG_OVERLAY);
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        tooltip = null;
        float anim = Math.min(1f, (System.currentTimeMillis() - openedAt) / 180f);
        int slide = (int) ((1 - anim) * (1 - anim) * 16);
        renderBackground(ctx, mouseX, mouseY, delta);
        ctx.getMatrices().pushMatrix();
        ctx.getMatrices().translate(0, slide);
        int my = mouseY - slide;

        // window + rail
        rounded(ctx, wx - 1, wy - 1, ww + 2, wh + 2, 9, 0x33E6C4BA);
        rounded(ctx, wx, wy, ww, wh, 8, BG_WINDOW);
        rounded(ctx, wx, wy, 40, wh, 8, BG_COMPONENT);
        ctx.fill(wx + 32, wy, wx + 40, wy + wh, BG_COMPONENT);
        ctx.fill(wx + 40, wy, wx + 41, wy + wh, ACCENT_DIM);

        // title bar
        ctx.drawText(textRenderer, Text.literal("MACRO").withColor(ACCENT).append(Text.literal(" HUB").withColor(TEXT)), wx + 48, wy + 11, TEXT, false);
        String sub = settingsPage() ? "Settings" : !search.isBlank() ? "Search" : category;
        ctx.drawText(textRenderer, "/  " + sub, wx + 48 + textRenderer.getWidth("MACRO HUB") + 6, wy + 11, TEXT_MUTED, false);
        rounded(ctx, wx + ww - 8 - 150, wy + 6, 150, 17, 4, BG_ELEVATED);
        ctx.drawText(textRenderer, "\u2315", wx + ww - 8 - 150 + 5, wy + 10, TEXT_MUTED, false);

        // rail icons
        int y = wy + 34;
        for (int i = 0; i < Hub.CATEGORIES.size(); i++) {
            String cat = Hub.CATEGORIES.get(i);
            boolean on = cat.equals(category) && search.isBlank();
            boolean hover = in(mouseX, my, wx + 6, y, 28, 28);
            if (on || hover) rounded(ctx, wx + 6, y, 28, 28, 6, on ? ACCENT_DIM : HOVER);
            if (on) ctx.fill(wx + 1, y + 8, wx + 3, y + 20, ACCENT);
            String ic = ICONS[Math.min(i, ICONS.length - 1)];
            ctx.drawText(textRenderer, ic, wx + 20 - textRenderer.getWidth(ic) / 2, y + 10, on ? ACCENT : TEXT_MUTED, false);
            boolean anyRunning = false;
            for (Macro m : Hub.MACROS) if (m.category.equals(cat) && m.running()) anyRunning = true;
            if (anyRunning) rounded(ctx, wx + 28, y + 3, 4, 4, 2, GREEN);
            if (hover) tooltip = cat;
            y += 34;
        }
        int gy = wy + wh - 36;
        boolean gearHover = in(mouseX, my, wx + 6, gy, 28, 28);
        if (settingsPage() || gearHover) rounded(ctx, wx + 6, gy, 28, 28, 6, settingsPage() ? ACCENT_DIM : HOVER);
        ctx.drawText(textRenderer, "\u2699", wx + 20 - textRenderer.getWidth("\u2699") / 2, gy + 10, settingsPage() ? ACCENT : TEXT_MUTED, false);
        if (gearHover) tooltip = "Hub settings";

        if (!settingsPage()) drawCards(ctx, mouseX, my);
        drawSettings(ctx, mouseX, my);

        // text boxes get a V5 inset behind them
        for (var d : children()) {
            if (d instanceof TextFieldWidget f && f != searchBox) rounded(ctx, f.getX() - 4, f.getY() - 5, f.getWidth() + 8, 18, 4, BG_INSET);
        }
        super.render(ctx, mouseX, my, delta);
        ctx.getMatrices().popMatrix();

        if (tooltip != null && !tooltip.isEmpty()) {
            List<OrderedText> lines = textRenderer.wrapLines(Text.literal(tooltip), 200);
            int tw = 0;
            for (OrderedText l : lines) tw = Math.max(tw, textRenderer.getWidth(l));
            int tx = Math.min(mouseX + 10, width - tw - 10), ty = Math.min(mouseY + 10, height - lines.size() * 10 - 10);
            rounded(ctx, tx - 4, ty - 4, tw + 8, lines.size() * 10 + 6, 4, 0xFA1C1F26);
            for (int i = 0; i < lines.size(); i++) ctx.drawText(textRenderer, lines.get(i), tx, ty + i * 10, 0xFFF0F0F0, false);
        }
    }

    private void drawCards(DrawContext ctx, int mx, int my) {
        List<Macro> list = visibleMacros();
        int rows = Math.max(1, (wy + wh - 8 - top) / 34);
        int y = top;
        if (list.isEmpty()) ctx.drawText(textRenderer, search.isBlank() ? "Nothing here yet." : "No macros match.", listX + 4, top + 4, TEXT_MUTED, false);
        for (int k = listScroll; k < list.size() && k < listScroll + rows; k++) {
            Macro m = list.get(k);
            boolean sel = m == selected;
            boolean hover = in(mx, my, listX, y, listW, 30);
            rounded(ctx, listX, y, listW, 30, 5, sel ? BG_ELEVATED : hover ? HOVER : BG_COMPONENT);
            if (sel) ctx.fill(listX, y + 7, listX + 2, y + 23, ACCENT);
            int textW = listW - (m.startable() ? 42 : 14);
            ctx.drawText(textRenderer, textRenderer.trimToWidth(m.name, textW), listX + 8, y + 6, sel ? ACCENT : TEXT, false);
            String st = m.running() ? m.status() : m.description;
            ctx.drawText(textRenderer, textRenderer.trimToWidth(st == null ? "" : st, textW), listX + 8, y + 17, m.running() ? 0xFFB5E8CF : TEXT_MUTED, false);
            if (m.startable()) {
                boolean sh = in(mx, my, listX + listW - 30, y + 9, 24, 12);
                toggleSwitch(ctx, listX + listW - 30, y + 9, m.running(), sh);
                if (sh) tooltip = m.running() ? "Stop" : "Start";
            }
            if (hover && !in(mx, my, listX + listW - 30, y + 9, 24, 12) && !m.running()) tooltip = m.description;
            y += 34;
        }
        if (list.size() > rows) {
            int trackH = wy + wh - 8 - top, barH = Math.max(12, trackH * rows / list.size());
            int barY = top + (trackH - barH) * listScroll / Math.max(1, list.size() - rows);
            ctx.fill(listX + listW + 3, barY, listX + listW + 5, barY + barH, 0x66E6C4BA);
        }
    }

    private void drawSettings(DrawContext ctx, int mx, int my) {
        rounded(ctx, setX, top, setW, wy + wh - 8 - top, 6, BG_COMPONENT);
        if (settingsPage()) {
            ctx.drawText(textRenderer, "Hub settings", setX + 8, top + 7, ACCENT, false);
        } else if (selected != null) {
            Macro m = selected;
            int y = top + 7;
            ctx.drawText(textRenderer, m.name, setX + 8, y, TEXT, false);
            if (m.startable()) {
                String st = m.running() ? "\u25CF RUNNING" : "\u25CB OFF";
                ctx.drawText(textRenderer, st, setX + setW - 8 - textRenderer.getWidth(st), y, m.running() ? GREEN : TEXT_MUTED, false);
            }
            y = top + 18;
            List<OrderedText> desc = textRenderer.wrapLines(Text.literal(m.description), setW - 12);
            for (int i = 0; i < Math.min(3, desc.size()); i++) ctx.drawText(textRenderer, desc.get(i), setX + 8, y + i * 10, TEXT_MUTED, false);
            y += descLines(m) * 10 + 2;
            if (m.startable() && m.running()) ctx.drawText(textRenderer, textRenderer.trimToWidth(m.status(), setW - 16), setX + 8, y, 0xFFB5E8CF, false);
            int by = buttonsY(), bx = setX + 6;
            if (m.startable()) {
                pill(ctx, bx, by, 52, 16, m.running() ? "Stop" : "Start", in(mx, my, bx, by, 52, 16), !m.running());
                bx += 56;
                String key = m.key == null ? "-" : m.key.getBoundKeyLocalizedText().getString();
                boolean h2 = in(mx, my, bx, by, 90, 16);
                pill(ctx, bx, by, 90, 16, "Key: " + key, h2, false);
                if (h2) tooltip = "Set its on/off key (Controls > Key Binds > Macro Hub)";
                bx += 94;
            }
            if (m.ownScreen(this) != null) pill(ctx, bx, by, 80, 16, "Full settings", in(mx, my, bx, by, 80, 16), false);
            ctx.fill(setX + 8, by + 20, setX + setW - 8, by + 21, ACCENT_DIM);
        } else {
            ctx.drawText(textRenderer, "Pick a macro.", setX + 8, top + 4, TEXT_MUTED, false);
            return;
        }

        int rowsTop = headerBottom();
        List<Setting> settings = currentSettings();
        int rows = Math.max(1, (wy + wh - 8 - rowsTop) / 22);
        int ctrlW = Math.min(120, setW / 2), ctrlX = setX + setW - 8 - ctrlW;
        if (settings.isEmpty()) ctx.drawText(textRenderer, "No settings.", setX + 8, rowsTop + 6, TEXT_MUTED, false);
        for (int k = setScroll; k < settings.size() && k < setScroll + rows; k++) {
            Setting s = settings.get(k);
            int ry = rowsTop + (k - setScroll) * 22;
            boolean rowHover = in(mx, my, setX, ry, setW, 22);
            if (s instanceof Setting.Info info) {
                ctx.drawText(textRenderer, textRenderer.trimToWidth(info.text.get(), setW - 16), setX + 8, ry + 7, TEXT_MUTED, false);
                continue;
            }
            if (s instanceof Setting.Action) {
                boolean h = in(mx, my, setX + 6, ry + 2, setW - 12, 18);
                pill(ctx, setX + 6, ry + 2, setW - 12, 18, s.name, h, false);
                if (h && !s.tip.isEmpty()) tooltip = s.tip;
                continue;
            }
            if (rowHover) rounded(ctx, setX + 3, ry + 1, setW - 6, 20, 4, 0x10FFFFFF);
            ctx.drawText(textRenderer, textRenderer.trimToWidth(s.name, setW - ctrlW - 20), setX + 8, ry + 7, TEXT, false);
            if (rowHover && !s.tip.isEmpty() && mx < ctrlX) tooltip = s.tip;
            if (s instanceof Setting.Toggle t) {
                toggleSwitch(ctx, ctrlX + ctrlW - 26, ry + 5, t.get.getAsBoolean(), in(mx, my, ctrlX + ctrlW - 26, ry + 5, 26, 12));
            } else if (s instanceof Setting.Choice c) {
                boolean h = in(mx, my, ctrlX, ry + 2, ctrlW, 18);
                rounded(ctx, ctrlX, ry + 2, ctrlW, 18, 4, h ? HOVER : BG_ELEVATED);
                ctx.drawText(textRenderer, textRenderer.trimToWidth(c.get.get(), ctrlW - 22), ctrlX + 6, ry + 7, ACCENT, false);
                ctx.drawText(textRenderer, "\u25BE", ctrlX + ctrlW - 11, ry + 7, TEXT_MUTED, false);
                if (h) tooltip = "Click: next   Right-click: back";
            } else if (s instanceof Setting.Number n) {
                int v = n.get.getAsInt();
                float f = n.max == n.min ? 0 : (v - n.min) / (float) (n.max - n.min);
                int ty = ry + 15;
                rounded(ctx, ctrlX, ty, ctrlW, 3, 1, BG_INSET);
                rounded(ctx, ctrlX, ty, Math.max(3, (int) (ctrlW * f)), 3, 1, ACCENT);
                rounded(ctx, ctrlX + (int) (ctrlW * f) - 3, ty - 2, 7, 7, 3, dragging == n ? ACCENT : TEXT);
                String val = v + n.unit;
                ctx.drawText(textRenderer, val, ctrlX + ctrlW - textRenderer.getWidth(val), ry + 4, ACCENT, false);
                if (in(mx, my, ctrlX - 4, ry + 3, ctrlW + 8, 16)) tooltip = (s.tip.isEmpty() ? "" : s.tip + " - ") + "drag to change, right-click: -" + n.step;
            }
        }
        if (settings.size() > rows) {
            int trackH = wy + wh - 8 - rowsTop, barH = Math.max(12, trackH * rows / settings.size());
            int barY = rowsTop + (trackH - barH) * setScroll / Math.max(1, settings.size() - rows);
            ctx.fill(setX + setW - 3, barY, setX + setW - 1, barY + barH, 0x66E6C4BA);
        }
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

package com.warbanner.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.warbanner.battle.Pace;
import com.warbanner.battle.Kit;
import com.warbanner.battle.Formation;
import com.warbanner.battle.OrderLayout;
import com.warbanner.battle.UnitType;
import com.warbanner.net.OrderPayload;
import com.warbanner.net.SquadInfo;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * RTS command view. The player body stays put; the camera is a client-only Marker entity.
 * Every command is a rebindable key (Options > Controls > War Banner) and also a button on the orders panel.
 * To add a command: add a KeyMapping in RtsKeys and one line in buildCommands().
 */
public class RtsScreen extends Screen {
    private static final int GOLD = 0xFFC9A227, BRONZE = 0xFF8A6A1F, DARK = 0xE0201A14, PANEL = 0xE6140F0A;
    private static final int PARCH = 0xFFD8C9A0, RED = 0xFFAA2222, BLUE = 0xFF2244AA, GRAY = 0xFF777777, GREEN = 0xFF3E9B3E;
    private static final int MM_CELLS = 40, MM_CELL = 6, MM_PX = 2, MM_SIZE = MM_CELLS * MM_PX;

    private Marker marker;
    private CameraType prevType;
    private Vec3 cam, prevCam;
    private float yaw, prevYaw, lastPartial;
    private float pitch = 55f, prevPitch = 55f;
    private double camHeight = 28;

    private boolean leftDown, rightDown;
    private double dragX, dragY, curX, curY;
    private Vec3 orderStart;
    private Vec3 orderBasisAnchor;
    private float orderBasisYaw;

    // HUD (drawn in a scaled "virtual" space so it stays compact at any GUI scale)
    private float S = 0.7f;
    private int vw, vh;
    private final ItemStack[] unitIcons = buildIcons();
    private record Cmd(String label, KeyMapping key, Runnable action, BooleanSupplier active) {}
    private record Btn(int x, int y, int w, int h, Cmd cmd) {}
    private final List<Cmd> cmds = new ArrayList<>();
    private final List<Btn> buttons = new ArrayList<>();
    private final List<int[]> cardRects = new ArrayList<>();
    private final List<SquadInfo> cardSquads = new ArrayList<>();
    private int barTop = 9999;
    private boolean showMini = false;
    private final int[] mini = new int[MM_CELLS * MM_CELLS];
    private int mapCx, mapCz, tickCounter;

    public RtsScreen() {
        super(Component.literal("RTS Command View"));
        buildCommands();
    }

    private static ItemStack[] buildIcons() {
        ItemStack[] out = new ItemStack[UnitType.values().length];
        for (UnitType u : UnitType.values()) out[u.ordinal()] = new ItemStack(u.icon());
        return out;
    }

    private void buildCommands() {
        cmds.add(new Cmd("Line", RtsKeys.LINE, () -> sendFormation(0), () -> activeFormation() == 0));
        cmds.add(new Cmd("Column", RtsKeys.COLUMN, () -> sendFormation(1), () -> activeFormation() == 1));
        cmds.add(new Cmd("Wedge", RtsKeys.WEDGE, () -> sendFormation(2), () -> activeFormation() == 2));
        cmds.add(new Cmd("Slim", RtsKeys.NARROW, () -> sendWidth(hasShiftDown() ? -5 : -1), () -> false));
        cmds.add(new Cmd("Wide", RtsKeys.WIDEN, () -> sendWidth(hasShiftDown() ? 5 : 1), () -> false));
        cmds.add(new Cmd("Halt", RtsKeys.HALT, this::sendHalt, () -> false));
        cmds.add(new Cmd("Hold", RtsKeys.HOLD, this::sendHold, this::activeHold));
        cmds.add(new Cmd("Walk", RtsKeys.WALK, () -> sendPace(0), () -> activePace() == 0));
        cmds.add(new Cmd("Run", RtsKeys.RUN, () -> sendPace(1), () -> activePace() == 1));
        cmds.add(new Cmd("Charge", RtsKeys.CHARGE, () -> sendPace(2), () -> activePace() == 2));
        cmds.add(new Cmd("Shove", RtsKeys.SHOVE, this::sendShove, this::activeShove));
    }

    private int activePace() {
        for (SquadInfo s : ClientState.squads) if (ClientState.selected.contains(s.id())) return s.pace();
        return -1;
    }

    private void sendShove() {
        if (ClientState.selected.isEmpty()) return;
        PacketDistributor.sendToServer(new OrderPayload(7, new ArrayList<>(ClientState.selected), 0, 0, 0, 0, 0, 0, 0));
    }

    private boolean activeShove() {
        for (SquadInfo s : ClientState.squads)
            if (ClientState.selected.contains(s.id()) && s.shoveReady() > 0) return true;
        return false;
    }

    private void sendPace(int pace) {
        if (ClientState.selected.isEmpty()) return;
        List<Integer> ids = new ArrayList<>(ClientState.selected);
        ClientState.localPace(ids, pace);
        PacketDistributor.sendToServer(new OrderPayload(6, ids, 0, 0, 0, 0, 0, 0, pace));
    }

    private int activeFormation() {
        if (ClientState.selected.isEmpty()) return -1;
        for (SquadInfo s : ClientState.squads) if (ClientState.selected.contains(s.id())) return s.formation();
        return -1;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override
    protected void init() {
        computeScale();
        if (marker != null) return;
        var mc = this.minecraft;
        marker = EntityType.MARKER.create(mc.level);
        int ground = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING,
                Mth.floor(mc.player.getX()), Mth.floor(mc.player.getZ()));
        cam = prevCam = new Vec3(mc.player.getX(), ground + camHeight, mc.player.getZ());
        yaw = prevYaw = mc.player.getYRot();
        prevType = mc.options.getCameraType();
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        mc.setCameraEntity(marker);
        applyCamera();
        refreshMinimap();
    }

    @Override
    public void removed() {
        var mc = this.minecraft;
        if (mc == null) return;
        mc.setCameraEntity(mc.player);
        if (prevType != null) mc.options.setCameraType(prevType);
    }

    private void computeScale() {
        S = Mth.clamp(this.height / 520f, 0.45f, 0.8f);
        vw = (int) (this.width / S);
        vh = (int) (this.height / S);
    }

    // ---------------------------------------------------------------- camera
    private void applyCamera() {
        marker.setPos(cam.x, cam.y, cam.z);
        marker.xo = prevCam.x; marker.yo = prevCam.y; marker.zo = prevCam.z;
        marker.xOld = prevCam.x; marker.yOld = prevCam.y; marker.zOld = prevCam.z;
        marker.setYRot(yaw); marker.yRotO = prevYaw;
        marker.setXRot(pitch); marker.xRotO = prevPitch;
    }

    private static boolean bound(long window, KeyMapping k) {
        return k.getKey().getType() == InputConstants.Type.KEYSYM && InputConstants.isKeyDown(window, k.getKey().getValue());
    }

    @Override
    public void tick() {
        var mc = this.minecraft;
        if (mc.level == null || mc.player == null) return;
        prevCam = cam; prevYaw = yaw; prevPitch = pitch;
        long w = mc.getWindow().getWindow();
        double speed = (0.45 + camHeight * 0.03) * (InputConstants.isKeyDown(w, GLFW.GLFW_KEY_LEFT_SHIFT) ? 2.0 : 1.0);
        double yr = yaw * Mth.DEG_TO_RAD;
        double fx = -Math.sin(yr), fz = Math.cos(yr), rx = -Math.cos(yr), rz = -Math.sin(yr);
        double mx = 0, mz = 0;
        if (bound(w, mc.options.keyUp)) { mx += fx; mz += fz; }
        if (bound(w, mc.options.keyDown)) { mx -= fx; mz -= fz; }
        if (bound(w, mc.options.keyRight)) { mx += rx; mz += rz; }
        if (bound(w, mc.options.keyLeft)) { mx -= rx; mz -= rz; }
        if (bound(w, RtsKeys.ROTATE_LEFT)) yaw -= 4f;
        if (bound(w, RtsKeys.ROTATE_RIGHT)) yaw += 4f;
        double nx = cam.x + mx * speed, nz = cam.z + mz * speed;
        int ground = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(nx), Mth.floor(nz));
        double targetY = ground + camHeight;
        double ny = Math.abs(targetY - cam.y) < 0.02 ? targetY : Mth.lerp(0.3, cam.y, targetY);
        cam = new Vec3(nx, ny, nz);
        applyCamera();
        if (++tickCounter % 20 == 0) refreshMinimap();
    }

    private void refreshMinimap() {
        var level = this.minecraft.level;
        mapCx = Mth.floor(cam.x); mapCz = Mth.floor(cam.z);
        for (int gz = 0; gz < MM_CELLS; gz++) {
            for (int gx = 0; gx < MM_CELLS; gx++) {
                int wx = mapCx + (gx - MM_CELLS / 2) * MM_CELL, wz = mapCz + (gz - MM_CELLS / 2) * MM_CELL;
                int h = level.getHeight(Heightmap.Types.WORLD_SURFACE, wx, wz) - 1;
                BlockPos bp = new BlockPos(wx, h, wz);
                int c = level.getBlockState(bp).getMapColor(level, bp).col;
                mini[gz * MM_CELLS + gx] = c == 0 ? 0xFF1B1B1B : (0xFF000000 | c);
            }
        }
    }

    // ---------------------------------------------------------------- projection helpers
    private record View(Vec3 pos, Vec3 look, Vec3 up, Vec3 right) {}

    private View view(float pt) {
        Vec3 p = prevCam.lerp(cam, pt);
        double yr = Mth.rotLerp(pt, prevYaw, yaw) * Mth.DEG_TO_RAD, pr = Mth.lerp(pt, prevPitch, pitch) * Mth.DEG_TO_RAD;
        double sy = Math.sin(yr), cy = Math.cos(yr), sp = Math.sin(pr), cp = Math.cos(pr);
        return new View(p, new Vec3(-sy * cp, -sp, cy * cp), new Vec3(-sy * sp, cp, cy * sp), new Vec3(-cy, 0, -sy));
    }

    private double tanHalf() { return Math.tan(this.minecraft.options.fov().get() * Mth.DEG_TO_RAD / 2.0); }

    private double[] project(Vec3 world, View v) {
        Vec3 rel = world.subtract(v.pos);
        double z = rel.dot(v.look);
        if (z < 0.5) return null;
        double t = tanHalf(), aspect = this.width / (double) this.height;
        double nx = rel.dot(v.right) / (z * t * aspect), ny = rel.dot(v.up) / (z * t);
        return new double[]{(nx + 1) / 2 * this.width, (1 - ny) / 2 * this.height};
    }

    private Vec3 groundPick(double mx, double my) {
        View v = view(lastPartial);
        double t = tanHalf(), aspect = this.width / (double) this.height;
        double nx = 2 * mx / this.width - 1, ny = 1 - 2 * my / this.height;
        Vec3 dir = v.look.add(v.right.scale(nx * t * aspect)).add(v.up.scale(ny * t)).normalize();
        Vec3 end = v.pos.add(dir.scale(400));
        BlockHitResult r = this.minecraft.level.clip(
                new ClipContext(v.pos, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, marker));
        return r.getType() == HitResult.Type.MISS ? null : r.getLocation();
    }

    // ---------------------------------------------------------------- rendering
    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) { /* keep the world visible */ }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        lastPartial = pt; curX = mx; curY = my;
        computeScale();
        View v = view(pt);

        drawBanners(g, v);
        drawSelectionBox(g);
        drawOrderPreview(g, v, mx, my);

        g.pose().pushPose();
        g.pose().scale(S, S, 1f);
        int umx = (int) (mx / S), umy = (int) (my / S);
        drawBottomBar(g, umx, umy);
        drawDetailPanel(g);
        if (showMini) drawMinimap(g);
        drawStrengthBar(g);
        g.drawString(this.font, "WASD pan | MMB-drag rotate | Scroll height | LMB or 1-9 select | RMB ground = move (drag = line), RMB enemy banner = attack, C halt | V hold | B/N/T walk/run/charge | F/G/H formation | R exit | all keys rebindable",
                86, barTop - 11, PARCH);
        g.pose().popPose();
    }

    private void drawBanners(GuiGraphics g, View v) {
        for (SquadInfo s : ClientState.squads) {
            double[] p = project(new Vec3(s.x(), s.y() + 3.5, s.z()), v);
            if (p == null) continue;
            boolean sel = ClientState.selected.contains(s.id());
            int col = s.team() == 0 ? RED : BLUE;
            int edge = sel ? GOLD : (s.mine() ? 0xFF000000 : GRAY);
            g.pose().pushPose();
            g.pose().translate((float) p[0], (float) p[1], 0f);
            g.pose().scale(0.75f, 0.75f, 1f);
            g.fill(-1, -18, 1, 2, BRONZE);                  // pole
            g.fill(1, -18, 23, -5, edge);                   // flag border
            g.fill(2, -17, 22, -6, col);                    // flag
            String cnt = Integer.toString(s.count());
            g.drawString(this.font, cnt, 12 - this.font.width(cnt) / 2, -15, 0xFFFFFFFF);
            g.fill(-4, -25, 6, -19, sel ? GOLD : 0xFF000000);   // status chip
            g.fill(-3, -24, 5, -20, s.mine() ? GREEN : RED);
            g.pose().popPose();
        }
    }

    private void drawSelectionBox(GuiGraphics g) {
        if (leftDown && Math.hypot(curX - dragX, curY - dragY) > 5) {
            int x1 = (int) Math.min(dragX, curX), x2 = (int) Math.max(dragX, curX);
            int y1 = (int) Math.min(dragY, curY), y2 = (int) Math.max(dragY, curY);
            g.fill(x1, y1, x2, y2, 0x2AC9A227);
            g.fill(x1, y1, x2, y1 + 1, GOLD); g.fill(x1, y2 - 1, x2, y2, GOLD);
            g.fill(x1, y1, x1 + 1, y2, GOLD); g.fill(x2 - 1, y1, x2, y2, GOLD);
        }
    }

    private void drawOrderPreview(GuiGraphics g, View v, int mx, int my) {
        if (!(rightDown && orderStart != null && !ClientState.selected.isEmpty())) return;
        Vec3 rawEnd = groundPick(mx, my);
        boolean dragging = rawEnd != null && Math.hypot(curX - dragX, curY - dragY) > 6;
        Vec3 end = dragging ? rawEnd : orderStart;
        List<SquadInfo> sel = new ArrayList<>();
        for (int id : ClientState.selected)
            for (SquadInfo si : ClientState.squads) if (si.id() == id) sel.add(si);
        if (sel.isEmpty()) return;
        List<Integer> counts = new ArrayList<>();
        for (SquadInfo ci : sel) counts.add(ci.count());
        SquadInfo f0 = sel.get(0);
        Vec3 basisAnchor = orderBasisAnchor != null ? orderBasisAnchor : new Vec3(f0.x(), f0.y(), f0.z());
        float basisYaw = orderBasisAnchor != null ? orderBasisYaw : f0.yaw();
        List<OrderLayout.Slot> layout = OrderLayout.compute(counts, orderStart, end, basisAnchor, basisYaw);
        if (dragging) {
            double[] pa = project(orderStart, v), pb = project(OrderLayout.clampEnd(counts, orderStart, end), v);
            if (pa != null && pb != null) dotted(g, pa, pb);
        }
        for (int k = 0; k < sel.size(); k++) {
            SquadInfo si = sel.get(k);
            OrderLayout.Slot slot = layout.get(k);
            for (Vec3 wp : Formation.values()[si.formation()].slots(si.count(), slot.anchor(), slot.yaw(),
                    slot.width() > 0 ? slot.width() : si.width())) {
                double[] sp = project(wp, v);
                if (sp != null) ghost(g, (int) sp[0], (int) sp[1]);
            }
        }
    }

    /** Small icons: a sword for swordsmen, sword + shield for shieldmen, the polearm for the rest. */
    private void drawUnitIcon(GuiGraphics g, SquadInfo s, int x, int y, int cw) {
        ItemStack main = unitIcons[Mth.clamp(s.unit(), 0, unitIcons.length - 1)];
        boolean both = s.unit() == UnitType.SHIELDMAN.ordinal();
        float sc = 0.7f;                                                   // 16 px -> ~11 px
        int w = Math.round(16 * sc), total = both ? w * 2 - 2 : w;
        int ix = x + (cw - total) / 2, iy = y + 8;
        g.pose().pushPose();
        g.pose().scale(sc, sc, 1f);
        g.renderItem(main, Math.round(ix / sc), Math.round(iy / sc));
        if (both) g.renderItem(new ItemStack(Items.SHIELD), Math.round((ix + w - 2) / sc), Math.round(iy / sc));
        g.pose().popPose();
    }

    /** Detail for the selected squads: what they are, how they feel and what the shield-bearers can do. */
    private void drawDetailPanel(GuiGraphics g) {
        List<SquadInfo> sel = new ArrayList<>();
        for (SquadInfo s : ClientState.squads) if (s.mine() && ClientState.selected.contains(s.id())) sel.add(s);
        if (sel.isEmpty()) return;
        int men = 0, hp = 0, st = 0, c = 0, w = 0, sh = 0, r = 0, shields = 0, ready = 0;
        for (SquadInfo s : sel) {
            men += s.count(); hp += s.health() * s.count(); st += s.stamina() * s.count();
            c += s.confident(); w += s.worried(); sh += s.shaken(); r += s.routing();
            shields += s.shields(); ready += s.shoveReady();
        }
        SquadInfo f = sel.get(0);
        String title = sel.size() == 1 ? "Squad #" + f.id() + "  " + UnitType.values()[Mth.clamp(f.unit(), 0, UnitType.values().length - 1)].label
                : sel.size() + " squads selected";
        String[] lines = {
                title,
                (sel.size() == 1 ? "Kit: " + Kit.values()[Mth.clamp(f.kit(), 0, Kit.values().length - 1)].label : "Soldiers: " + men)
                        + "   Pace: " + Pace.of(f.pace()).label,
                "Men " + men + "   Health " + (men > 0 ? hp / men : 0) + "%   Stamina " + (men > 0 ? st / men : 0) + "%",
                "Confident " + c + "  Worried " + w + "  Shaken " + sh + "  Routing " + r,
                shields > 0 ? "Shield push ready " + ready + "/" + shields + "  (" + RtsKeys.SHOVE.getTranslatedKeyMessage().getString() + ")" : "No shield-bearers",
        };
        int pw = 0;
        for (String l : lines) pw = Math.max(pw, this.font.width(l));
        pw += 10;
        int ph = lines.length * 10 + 8, px = vw - pw - 8, py = barTop - ph - 4;
        g.fill(px - 1, py - 1, px + pw + 1, py + ph + 1, BRONZE);
        g.fill(px, py, px + pw, py + ph, PANEL);
        for (int i = 0; i < lines.length; i++)
            g.drawString(this.font, lines[i], px + 5, py + 5 + i * 10, i == 0 ? GOLD : PARCH);
    }

    private void drawBottomBar(GuiGraphics g, int mx, int my) {
        cardRects.clear(); cardSquads.clear(); buttons.clear();
        List<SquadInfo> mine = new ArrayList<>();
        for (SquadInfo s : ClientState.squads) if (s.mine()) mine.add(s);

        int ch = 76, n = Math.max(1, mine.size());
        int cw = Mth.clamp((vw - 340) / n - 3, 22, 36);
        int total = mine.size() * (cw + 3) - 3;
        int x0 = Math.max(84, (vw - total) / 2);
        int cardY = vh - ch - 6;
        barTop = cardY - 12;

        g.fill(0, barTop, vw, vh, PANEL);
        g.fill(0, barTop, vw, barTop + 2, BRONZE);
        g.fill(0, barTop + 2, vw, barTop + 3, GOLD);

        // unit cards: icon, count, formation shape, id, real average health
        for (int i = 0; i < mine.size(); i++) {
            SquadInfo s = mine.get(i);
            boolean sel = ClientState.selected.contains(s.id());
            int x = x0 + i * (cw + 3), y = sel ? cardY - 5 : cardY;
            cardRects.add(new int[]{x, y, cw, ch}); cardSquads.add(s);
            if (i < 9) g.drawString(this.font, Integer.toString(i + 1), x + 1, y - 10, sel ? GOLD : PARCH);
            g.fill(x - 1, y - 1, x + cw + 1, y + ch + 1, sel ? GOLD : BRONZE);
            g.fill(x, y, x + cw, y + ch, DARK);
            g.fill(x, y, x + cw, y + 3, s.team() == 0 ? RED : BLUE);
            if (s.hold()) g.drawString(this.font, "H", x + cw - 7, y + 4, GOLD);
            String pc = s.pace() == 2 ? "C" : s.pace() == 1 ? "R" : "W";
            g.drawString(this.font, pc, x + 3, y + 4, s.pace() == 2 ? RED : s.pace() == 1 ? 0xFFD9A400 : PARCH);
            drawUnitIcon(g, s, x, y, cw);
            String cnt = Integer.toString(s.count());
            g.drawString(this.font, cnt, x + (cw - this.font.width(cnt)) / 2, y + 22, 0xFFFFFFFF);
            Formation fm = Formation.values()[s.formation()];
            String shape = fm.name().substring(0, 1);
            if (fm != Formation.WEDGE && s.width() > 0) shape += s.width() + "x" + ((s.count() + s.width() - 1) / s.width());
            g.drawString(this.font, shape, x + (cw - this.font.width(shape)) / 2, y + 32, GOLD);
            String id = "#" + s.id();
            g.drawString(this.font, id, x + (cw - this.font.width(id)) / 2, y + 42, PARCH);
            // morale: a 1 px line for the squad average, and a segmented bar of how many men are in each stage
            int mw = (cw - 6) * Mth.clamp(s.morale(), 0, 100) / 100;
            int mc = s.morale() >= 60 ? GREEN : s.morale() >= 40 ? 0xFFD9A400 : s.morale() >= 20 ? 0xFFD9742B : RED;
            g.fill(x + 3, y + ch - 24, x + cw - 3, y + ch - 23, 0xFF000000);
            g.fill(x + 3, y + ch - 24, x + 3 + mw, y + ch - 23, mc);
            g.fill(x + 3, y + ch - 21, x + cw - 3, y + ch - 18, 0xFF000000);
            int mTot = Math.max(1, s.confident() + s.worried() + s.shaken() + s.routing()), mBw = cw - 6, mSx = x + 3;
            int[] mCnt = {s.confident(), s.worried(), s.shaken(), s.routing()};
            int[] mCol = {GREEN, 0xFFD9A400, 0xFFD9742B, RED};
            int mAcc = 0;
            for (int mi = 0; mi < 4; mi++) {
                int mFrom = mBw * mAcc / mTot; mAcc += mCnt[mi]; int mTo = mBw * mAcc / mTot;
                if (mTo > mFrom) g.fill(mSx + mFrom, y + ch - 21, mSx + mTo, y + ch - 18, mCol[mi]);
            }
            int sw = (cw - 6) * Mth.clamp(s.stamina(), 0, 100) / 100;          // stamina: blue bar above health
            g.fill(x + 3, y + ch - 14, x + cw - 3, y + ch - 11, 0xFF000000);
            g.fill(x + 3, y + ch - 14, x + 3 + sw, y + ch - 11, s.stamina() > 30 ? 0xFF3C8DCC : 0xFF8A5A2B);
            int hw = (cw - 6) * Mth.clamp(s.health(), 0, 100) / 100;
            g.fill(x + 3, y + ch - 7, x + cw - 3, y + ch - 4, 0xFF000000);
            g.fill(x + 3, y + ch - 7, x + 3 + hw, y + ch - 4, s.health() > 50 ? GREEN : (s.health() > 25 ? 0xFFD9A400 : RED));
            if (s.routing() > 0) {                                             // men are running: count, and a wash if most have broken
                if (s.routing() * 2 >= s.count()) g.fill(x, y + 3, x + cw, y + ch, 0x77AA0000);
                String rl = "R" + s.routing();
                g.drawString(this.font, rl, x + (cw - this.font.width(rl)) / 2, y + 14, 0xFFFF6A5A);
            }
        }

        // faction banner + commander portrait (you)
        int px = 10, py = barTop + 8;
        int fcol = GOLD;
        for (SquadInfo s : ClientState.squads) if (s.mine()) { fcol = s.team() == 0 ? RED : BLUE; break; }
        int bx = px + 14, by = barTop - 34;
        g.fill(bx, by, bx + 2, barTop, BRONZE);
        g.fill(bx + 2, by + 2, bx + 26, by + 30, GOLD);
        g.fill(bx + 3, by + 3, bx + 25, by + 29, fcol);
        g.fill(bx + 12, by + 8, bx + 16, by + 24, PARCH);
        g.fill(bx + 8, by + 13, bx + 20, by + 17, PARCH);
        g.fill(px - 2, py - 2, px + 50, py + 50, GOLD);
        g.fill(px - 1, py - 1, px + 49, py + 49, BRONZE);
        g.fill(px, py, px + 48, py + 48, DARK);
        PlayerFaceRenderer.draw(g, this.minecraft.player.getSkin(), px + 3, py + 3, 42);
        String name = this.minecraft.player.getName().getString();
        g.drawString(this.font, name, px + 24 - this.font.width(name) / 2, py + 52 - 1, PARCH);

        // orders panel: generated from the command list, with live key names
        int cols = 4, bw = 46, bh = 15, gap = 3;
        int rows = (cmds.size() + cols - 1) / cols;
        int pw = cols * bw + (cols - 1) * gap + 10, ph = 14 + rows * (bh + gap) + 3;
        int panelX = vw - pw - 8, panelY = barTop + 8;
        g.fill(panelX - 2, panelY - 2, panelX + pw + 2, panelY + ph + 2, GOLD);
        g.fill(panelX - 1, panelY - 1, panelX + pw + 1, panelY + ph + 1, BRONZE);
        g.fill(panelX, panelY, panelX + pw, panelY + ph, DARK);
        g.drawString(this.font, "ORDERS", panelX + 5, panelY + 3, GOLD);
        for (int i = 0; i < cmds.size(); i++) {
            Cmd c = cmds.get(i);
            int bx2 = panelX + 5 + (i % cols) * (bw + gap), by2 = panelY + 14 + (i / cols) * (bh + gap);
            Btn b = new Btn(bx2, by2, bw, bh, c);
            buttons.add(b);
            boolean hover = mx >= bx2 && mx < bx2 + bw && my >= by2 && my < by2 + bh;
            boolean active = c.active.getAsBoolean();
            g.fill(bx2, by2, bx2 + bw, by2 + bh, active ? GOLD : BRONZE);
            g.fill(bx2 + 1, by2 + 1, bx2 + bw - 1, by2 + bh - 1, hover ? 0xFF3A2D18 : DARK);
            String key = c.key.getTranslatedKeyMessage().getString();
            String label = this.font.plainSubstrByWidth(key + " " + c.label, bw - 4);
            g.drawString(this.font, label, bx2 + 3, by2 + 4, active ? GOLD : PARCH);
        }
    }

    private void drawMinimap(GuiGraphics g) {
        int x0 = vw - MM_SIZE - 10, y0 = 10;
        g.fill(x0 - 3, y0 - 3, x0 + MM_SIZE + 3, y0 + MM_SIZE + 3, GOLD);
        g.fill(x0 - 2, y0 - 2, x0 + MM_SIZE + 2, y0 + MM_SIZE + 2, BRONZE);
        for (int gz = 0; gz < MM_CELLS; gz++)
            for (int gx = 0; gx < MM_CELLS; gx++) {
                int px = x0 + gx * MM_PX, py = y0 + gz * MM_PX;
                g.fill(px, py, px + MM_PX, py + MM_PX, mini[gz * MM_CELLS + gx]);
            }
        for (SquadInfo s : ClientState.squads) {
            double dx = (s.x() - mapCx) / MM_CELL * MM_PX + MM_SIZE / 2.0, dz = (s.z() - mapCz) / MM_CELL * MM_PX + MM_SIZE / 2.0;
            if (dx < 3 || dz < 3 || dx > MM_SIZE - 3 || dz > MM_SIZE - 3) continue;
            int px = x0 + (int) dx, py = y0 + (int) dz;
            g.fill(px - 3, py - 3, px + 3, py + 3, ClientState.selected.contains(s.id()) ? GOLD : 0xFF000000);
            g.fill(px - 2, py - 2, px + 2, py + 2, s.team() == 0 ? RED : BLUE);
        }
        double cx = (cam.x - mapCx) / MM_CELL * MM_PX + MM_SIZE / 2.0, cz = (cam.z - mapCz) / MM_CELL * MM_PX + MM_SIZE / 2.0;
        if (cx > 2 && cz > 2 && cx < MM_SIZE - 2 && cz < MM_SIZE - 2) {
            int px = x0 + (int) cx, py = y0 + (int) cz;
            g.fill(px - 3, py - 1, px + 3, py + 1, 0xFFFFFFFF);
            g.fill(px - 1, py - 3, px + 1, py + 3, 0xFFFFFFFF);
        }
    }

    /** Army strength by headcount, plus who is ahead. Later this will weigh morale, quality and position. */
    private void drawStrengthBar(GuiGraphics g) {
        int red = 0, blue = 0;
        for (SquadInfo s : ClientState.squads) { if (s.team() == 0) red += s.count(); else blue += s.count(); }
        int bw = 200, x = vw / 2 - bw / 2, y = 6;
        g.fill(x - 2, y - 2, x + bw + 2, y + 14, GOLD);
        g.fill(x - 1, y - 1, x + bw + 1, y + 13, BRONZE);
        int total = red + blue, rw = total == 0 ? bw / 2 : (int) (bw * (red / (double) total));
        g.fill(x, y, x + rw, y + 12, RED);
        g.fill(x + rw, y, x + bw, y + 12, BLUE);
        g.fill(x + bw / 2 - 1, y, x + bw / 2 + 1, y + 12, 0x88000000);
        g.drawString(this.font, Integer.toString(red), x + 4, y + 2, 0xFFFFFFFF);
        String b = Integer.toString(blue);
        g.drawString(this.font, b, x + bw - 4 - this.font.width(b), y + 2, 0xFFFFFFFF);
        if (total > 0) {
            int hi = Math.max(red, blue), lo = Math.min(red, blue);
            double ratio = hi / (double) Math.max(1, lo);
            String txt = ratio < 1.15 ? "Even battle"
                    : (red > blue ? "RED" : "BLUE") + " advantage " + String.format("%.1f", ratio) + " : 1";
            g.drawString(this.font, txt, vw / 2 - this.font.width(txt) / 2, y + 16, red == blue || ratio < 1.15 ? PARCH : (red > blue ? 0xFFE06060 : 0xFF6080E0));
        }
    }

    private void dotted(GuiGraphics g, double[] a, double[] b) {
        double dx = b[0] - a[0], dy = b[1] - a[1];
        int steps = (int) (Math.max(Math.abs(dx), Math.abs(dy)) / 4);
        for (int i = 0; i <= steps; i++) {
            int x = (int) (a[0] + dx * i / Math.max(steps, 1)), y = (int) (a[1] + dy * i / Math.max(steps, 1));
            g.fill(x, y, x + 2, y + 2, GOLD);
        }
    }

    private void ghost(GuiGraphics g, int x, int y) {
        g.fill(x - 2, y - 7, x + 2, y, 0xB0C9A227);
        g.fill(x - 1, y - 9, x + 1, y - 7, 0xB0D8C9A0);
    }

    // ---------------------------------------------------------------- order helpers
    private void sendFormation(int f) {
        if (ClientState.selected.isEmpty()) return;
        List<Integer> ids = new ArrayList<>(ClientState.selected);
        ClientState.localFormation(ids, f);
        PacketDistributor.sendToServer(new OrderPayload(1, ids, 0, 0, 0, 0, 0, 0, f));
    }

    private void sendWidth(int delta) {
        if (ClientState.selected.isEmpty()) return;
        List<Integer> ids = new ArrayList<>(ClientState.selected);
        ClientState.localWidth(ids, delta);
        PacketDistributor.sendToServer(new OrderPayload(2, ids, 0, 0, 0, 0, 0, 0, delta));
    }

    private boolean activeHold() {
        boolean any = false;
        for (SquadInfo s : ClientState.squads) if (ClientState.selected.contains(s.id())) { if (!s.hold()) return false; any = true; }
        return any;
    }

    private void sendHold() {
        if (ClientState.selected.isEmpty()) return;
        boolean on = !activeHold();
        List<Integer> ids = new ArrayList<>(ClientState.selected);
        ClientState.localHold(ids, on);
        PacketDistributor.sendToServer(new OrderPayload(5, ids, 0, 0, 0, 0, 0, 0, on ? 1 : 0));
    }

    private void sendHalt() {
        if (ClientState.selected.isEmpty()) return;
        PacketDistributor.sendToServer(new OrderPayload(4, new ArrayList<>(ClientState.selected), 0, 0, 0, 0, 0, 0, 0));
    }

    /** The enemy-team squad banner under the cursor, relative to the first selected squad. */
    private SquadInfo enemyAt(double mx, double my) {
        SquadInfo ref = null;
        for (SquadInfo s : ClientState.squads) if (ClientState.selected.contains(s.id())) { ref = s; break; }
        if (ref == null) return null;
        View v = view(lastPartial);
        SquadInfo best = null; double bestD = 22;
        for (SquadInfo s : ClientState.squads) {
            if (s.team() == ref.team()) continue;
            double[] p = project(new Vec3(s.x(), s.y() + 3.5, s.z()), v);
            if (p == null) continue;
            double d = Math.hypot(p[0] + 9 - mx, p[1] - 9 - my);
            if (d < bestD) { bestD = d; best = s; }
        }
        return best;
    }

    // ---------------------------------------------------------------- input
    private boolean overUi(double ux, double uy) {
        if (uy >= barTop) return true;
        int x0 = vw - MM_SIZE - 10;
        return showMini && ux >= x0 - 3 && uy >= 7 && uy <= 10 + MM_SIZE + 3;
    }

    /** Handles clicks on buttons, cards and the minimap (virtual coordinates). True if the click hit the HUD. */
    private boolean handleUiClick(double ux, double uy) {
        for (Btn b : buttons)
            if (ux >= b.x && ux < b.x + b.w && uy >= b.y && uy < b.y + b.h) { b.cmd.action.run(); return true; }
        for (int i = 0; i < cardRects.size(); i++) {
            int[] r = cardRects.get(i);
            if (ux >= r[0] && ux <= r[0] + r[2] && uy >= r[1] && uy <= r[1] + r[3]) {
                applySelection(List.of(cardSquads.get(i).id()), hasShiftDown());
                return true;
            }
        }
        if (showMini) {
            int x0 = vw - MM_SIZE - 10, y0 = 10;
            if (ux >= x0 && ux < x0 + MM_SIZE && uy >= y0 && uy < y0 + MM_SIZE) {
                double wx = mapCx + ((ux - x0) / MM_PX - MM_CELLS / 2.0) * MM_CELL;
                double wz = mapCz + ((uy - y0) / MM_PX - MM_CELLS / 2.0) * MM_CELL;
                cam = new Vec3(wx, cam.y, wz); prevCam = cam;
                applyCamera();
                return true;
            }
        }
        return overUi(ux, uy);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        double ux = mx / S, uy = my / S;
        if (button == 0) {
            if (handleUiClick(ux, uy)) return true;
            leftDown = true; dragX = mx; dragY = my; return true;
        }
        if (button == 2) return true;
        if (button == 1) {
            if (overUi(ux, uy)) return true;
            SquadInfo enemy = enemyAt(mx, my);
            if (enemy != null) {   // right-click an enemy banner = attack order
                PacketDistributor.sendToServer(new OrderPayload(3, new ArrayList<>(ClientState.selected),
                        enemy.id(), 0, 0, 0, 0, 0, 0));
                return true;
            }
            rightDown = true; dragX = mx; dragY = my; orderStart = groundPick(mx, my);
            orderBasisAnchor = null;
            for (int id : ClientState.selected) {
                for (SquadInfo squad : ClientState.squads) if (squad.id() == id) {
                    // Freeze short-order facing at mouse-down; live squad syncs otherwise
                    // make an idle placement preview rotate while it is being held.
                    orderBasisAnchor = new Vec3(squad.x(), squad.y(), squad.z());
                    orderBasisYaw = squad.yaw();
                    break;
                }
                if (orderBasisAnchor != null) break;
            }
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (button == 0 && leftDown) {
            leftDown = false;
            boolean shift = hasShiftDown();
            if (Math.hypot(mx - dragX, my - dragY) <= 5) clickSelect(mx, my, shift);
            else boxSelect(dragX, dragY, mx, my, shift);
            return true;
        }
        if (button == 1 && rightDown) {
            rightDown = false;
            Vec3 start = orderStart, end = groundPick(mx, my);
            orderStart = null;
            orderBasisAnchor = null;
            if (start == null || ClientState.selected.isEmpty()) return true;
            if (end == null || Math.hypot(mx - dragX, my - dragY) <= 6) end = start;
            PacketDistributor.sendToServer(new OrderPayload(0, new ArrayList<>(ClientState.selected),
                    start.x, start.y, start.z, end.x, end.y, end.z, 0));
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (button == 2) { // middle mouse: grab-rotate and tilt
            yaw -= (float) (dx * 0.4);
            pitch = Mth.clamp(pitch - (float) (dy * 0.3), 25f, 85f);
            prevYaw = yaw; prevPitch = pitch;
            applyCamera();
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        camHeight = Mth.clamp(camHeight - sy * 6, 6, 160);
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (RtsKeys.TOGGLE.matches(key, scan)) { this.onClose(); return true; }
        if (RtsKeys.MINIMAP.matches(key, scan)) { showMini = !showMini; return true; }
        for (int i = 0; i < RtsKeys.SELECT.size(); i++) {
            if (RtsKeys.SELECT.get(i).matches(key, scan)) {
                if (i < cardSquads.size()) applySelection(List.of(cardSquads.get(i).id()), hasShiftDown());
                return true;
            }
        }
        for (Cmd c : cmds) if (c.key.matches(key, scan)) { c.action.run(); return true; }
        return super.keyPressed(key, scan, mods);
    }

    private void clickSelect(double mx, double my, boolean shift) {
        View v = view(lastPartial);
        SquadInfo best = null; double bestD = 20;
        for (SquadInfo s : ClientState.squads) {
            if (!s.mine()) continue;
            double[] p = project(new Vec3(s.x(), s.y() + 3.5, s.z()), v);
            if (p == null) continue;
            double d = Math.hypot(p[0] + 9 - mx, p[1] - 9 - my);   // centred on the flag
            if (d < bestD) { bestD = d; best = s; }
        }
        if (best != null) applySelection(List.of(best.id()), shift);
        else if (!shift) ClientState.selected.clear();
    }

    private void boxSelect(double x1, double y1, double x2, double y2, boolean shift) {
        double lx = Math.min(x1, x2), hx = Math.max(x1, x2), ly = Math.min(y1, y2), hy = Math.max(y1, y2);
        View v = view(lastPartial);
        List<Integer> ids = new ArrayList<>();
        for (SquadInfo s : ClientState.squads) {
            if (!s.mine()) continue;
            double[] p = project(new Vec3(s.x(), s.y() + 3.5, s.z()), v);
            if (p != null && p[0] + 9 >= lx && p[0] + 9 <= hx && p[1] - 9 >= ly && p[1] - 9 <= hy) ids.add(s.id());
        }
        applySelection(ids, shift);
    }

    private void applySelection(List<Integer> ids, boolean add) {
        if (!add) ClientState.selected.clear();
        ClientState.selected.addAll(ids);
    }
}

package aim;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public class Modules {
    public static final List<Module> ALL = new ArrayList<>();
    public static final String[] slots = new String[9];
    public static String targetName = null;
    public static boolean openGui = false;

    public static Module find(String n) {
        for (Module m : ALL) if (m.name.equalsIgnoreCase(n)) return m;
        return null;
    }

    public static void init() {
        ALL.add(new KillAura());
        ALL.add(new TriggerBot());
        ALL.add(new AimAssist());
        ALL.add(new Criticals());
        ALL.add(new Hitbox());
        ALL.add(new AutoTotem());
        ALL.add(new AutoArmor());
        ALL.add(new AutoEat());
        ALL.add(new Sprint());
        ALL.add(new Speed());
        ALL.add(new Bhop());
        ALL.add(new Flight());
        ALL.add(new NoFall());
        ALL.add(new Step());
        ALL.add(new Jesus());
        ALL.add(new FullBright());
        ALL.add(new ESP());
        ALL.add(new Scaffold());
        ALL.add(new ChestStealer());
        ALL.add(new AutoWalk());
        ALL.add(new AutoRespawn());
        ALL.add(new AutoStrafe());
        ALL.add(new NoSlow());
        ALL.add(new SlotManager());
        ALL.add(new BackStab());
        ALL.add(new TargetStrike());
        ALL.add(new ShulkerPeek());
    }

    // =====================================================================
    // Version-proof helpers (Minecraft 26.x renamed several methods; these look them up at runtime)
    // =====================================================================

    /** Opens a screen whatever this version calls the method (gui.setScreen / setScreenAndShow / setScreen). */
    public static void openScreen(Minecraft mc, Screen s) {
        List<Object> targets = new ArrayList<>();
        try {
            Object g = mc.getClass().getField("gui").get(mc);
            if (g != null) targets.add(g);
        } catch (Throwable ignored) {}
        targets.add(mc);
        for (String name : new String[]{"setScreenAndShow", "setScreen"}) {
            for (Object tg : targets) {
                for (Method m : tg.getClass().getMethods()) {
                    if (m.getName().equals(name) && m.getParameterCount() == 1
                        && m.getParameterTypes()[0].isAssignableFrom(s.getClass())) {
                        try { m.invoke(tg, s); return; } catch (Throwable ignored) {}
                    }
                }
            }
        }
    }

    /** Inventory click: handleContainerInput (26.x) or handleInventoryMouseClick (older). type = PICKUP / QUICK_MOVE / SWAP */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static void click(Minecraft mc, int containerId, int slot, int button, String type) {
        try {
            Object gm = mc.gameMode;
            for (Method m : gm.getClass().getMethods()) {
                String n = m.getName();
                if ((n.equals("handleContainerInput") || n.equals("handleInventoryMouseClick")) && m.getParameterCount() == 5) {
                    Class<?> et = m.getParameterTypes()[3];
                    Object e = Enum.valueOf((Class) et, type);
                    m.invoke(gm, containerId, slot, button, e, mc.player);
                    return;
                }
            }
        } catch (Throwable ignored) {}
    }

    static void say(Minecraft mc, String text) {
        if (mc.player != null) mc.player.sendSystemMessage(Component.literal(text));
    }

    // =====================================================================
    // Shared helpers
    // =====================================================================
    static boolean ready(LocalPlayer p) { return p.getAttackStrengthScale(0.5f) >= 0.95f; }

    static boolean critReady(LocalPlayer p) {
        Module c = find("Criticals");
        if (c == null || !c.enabled || c.value >= 1) return true; // packet mode needs no fall
        return !p.onGround() && p.getDeltaMovement().y < 0 && p.fallDistance > 0;
    }

    static AbstractClientPlayer nearest(Minecraft mc, double range, double fov) {
        AbstractClientPlayer best = null;
        double bd = Double.MAX_VALUE;
        for (AbstractClientPlayer o : mc.level.players()) {
            if (o == mc.player || !o.isAlive() || o.isSpectator()) continue;
            double d = mc.player.distanceTo(o);
            if (d > range) continue;
            if (fov < 360 && Math.abs(yawDiff(mc.player, o)) > fov / 2) continue;
            if (d < bd) { bd = d; best = o; }
        }
        return best;
    }

    static float[] rotsTo(LocalPlayer p, Player t) {
        Vec3 eye = p.getEyePosition();
        Vec3 to = t.getBoundingBox().getCenter();
        double dx = to.x - eye.x, dy = to.y - eye.y, dz = to.z - eye.z;
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
        return new float[]{yaw, pitch};
    }

    static float wrap(float a) { a %= 360f; if (a >= 180f) a -= 360f; if (a < -180f) a += 360f; return a; }
    static float yawDiff(LocalPlayer p, Player t) { return wrap(rotsTo(p, t)[0] - p.getYRot()); }

    /** Player whose (inflated) hitbox is on the crosshair line within reach. */
    static Player ray(Minecraft mc, double reach, double inflate) {
        Vec3 from = mc.player.getEyePosition();
        Vec3 to = from.add(mc.player.getLookAngle().scale(reach));
        Player best = null;
        double bd = Double.MAX_VALUE;
        for (AbstractClientPlayer o : mc.level.players()) {
            if (o == mc.player || !o.isAlive() || o.isSpectator()) continue;
            AABB box = o.getBoundingBox().inflate(inflate);
            double d;
            if (box.contains(from)) d = 0;
            else {
                Optional<Vec3> hit = box.clip(from, to);
                if (hit.isEmpty()) continue;
                d = hit.get().distanceToSqr(from);
            }
            if (d < bd) { bd = d; best = o; }
        }
        return best;
    }

    /** Every attack goes through here: packet-crits first (if Criticals is on), then the hit. */
    static void attack(Minecraft mc, Player t) {
        LocalPlayer p = mc.player;
        Module c = find("Criticals");
        if (c != null && c.enabled && c.value >= 1 && p.onGround() && !p.isInWater() && !p.onClimbable()) {
            double x = p.getX(), y = p.getY(), z = p.getZ();
            p.connection.send(new ServerboundMovePlayerPacket.Pos(x, y + 0.0625, z, true, false));
            p.connection.send(new ServerboundMovePlayerPacket.Pos(x, y, z, false, false));
            p.connection.send(new ServerboundMovePlayerPacket.Pos(x, y + 1.1E-5, z, false, false));
            p.connection.send(new ServerboundMovePlayerPacket.Pos(x, y, z, false, false));
        }
        mc.gameMode.attack(p, t);
        p.swing(InteractionHand.MAIN_HAND);
    }

    static int hotbarSlot(LocalPlayer p, java.util.function.Predicate<ItemStack> f) {
        for (int i = 0; i < 9; i++) if (f.test(p.getInventory().getItem(i))) return i;
        return -1;
    }

    static int menuSlot(int invIndex) { return invIndex < 9 ? invIndex + 36 : invIndex; }

    static String key(ItemStack s) { return BuiltInRegistries.ITEM.getKey(s.getItem()).toString(); }

    // =====================================================================
    // COMBAT
    // =====================================================================
    static class KillAura extends Module {
        KillAura() { super("KillAura", 4.2); }
        public void tick(Minecraft mc) {
            // target the weakest player in range (finishes kills faster), ties -> closest
            AbstractClientPlayer t = null;
            double bh = Double.MAX_VALUE, bd = Double.MAX_VALUE;
            for (AbstractClientPlayer o : mc.level.players()) {
                if (o == mc.player || !o.isAlive() || o.isSpectator()) continue;
                double d = mc.player.distanceTo(o);
                if (d > value) continue;
                double h = o.getHealth() + o.getAbsorptionAmount();
                if (h < bh - 0.01 || (Math.abs(h - bh) <= 0.01 && d < bd)) { bh = h; bd = d; t = o; }
            }
            if (t == null) return;
            float[] r = rotsTo(mc.player, t);
            mc.player.setYRot(r[0]);
            mc.player.setXRot(r[1]);
            if (ready(mc.player) && critReady(mc.player)) attack(mc, t);
        }
    }

    static class TriggerBot extends Module {
        TriggerBot() { super("TriggerBot", 3.0); }
        public void tick(Minecraft mc) {
            if (!ready(mc.player) || !critReady(mc.player)) return;
            Player t = ray(mc, value, 0.0);
            if (t != null) attack(mc, t);
        }
    }

    static class AimAssist extends Module {
        AimAssist() { super("AimAssist", 0.35); }
        public void tick(Minecraft mc) {
            AbstractClientPlayer t = nearest(mc, 5.0, 110);
            if (t == null) return;
            float[] r = rotsTo(mc.player, t);
            float dy = wrap(r[0] - mc.player.getYRot());
            float dp = r[1] - mc.player.getXRot();
            mc.player.setYRot(mc.player.getYRot() + dy * (float) value);
            mc.player.setXRot(mc.player.getXRot() + dp * (float) value);
        }
    }

    // value >= 1 : packet crits on every hit (no jump needed). value < 1 : jump mode.
    static class Criticals extends Module {
        Criticals() { super("Criticals", 1); }
        public void tick(Minecraft mc) {
            if (value >= 1) return;
            AbstractClientPlayer t = nearest(mc, 4.5, 360);
            if (t != null && mc.player.onGround()) {
                Vec3 d = mc.player.getDeltaMovement();
                mc.player.setDeltaMovement(d.x, 0.42, d.z);
            }
        }
    }

    // Big hitbox: left click hits any player whose enlarged box is on your crosshair line
    static class Hitbox extends Module {
        Hitbox() { super("Hitbox", 1.0); }
        public void tick(Minecraft mc) {
            if (!mc.options.keyAttack.isDown() || !ready(mc.player)) return;
            Player t = ray(mc, 4.5, value);
            if (t != null) attack(mc, t);
        }
    }

    // =====================================================================
    // DEFENCE
    // =====================================================================
    static class AutoTotem extends Module {
        int cd;
        AutoTotem() { super("AutoTotem", 0); }
        public void tick(Minecraft mc) {
            if (cd > 0) { cd--; return; }
            LocalPlayer p = mc.player;
            if (p.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) return;
            for (int i = 0; i < 36; i++) {
                if (p.getInventory().getItem(i).is(Items.TOTEM_OF_UNDYING)) {
                    click(mc, p.inventoryMenu.containerId, menuSlot(i), 40, "SWAP");
                    cd = 1;
                    return;
                }
            }
        }
    }

    // fills empty armor slots AND upgrades to better material (netherite > diamond > iron ...)
    static class AutoArmor extends Module {
        int cd;
        AutoArmor() { super("AutoArmor", 0); }
        static int rank(ItemStack s) {
            String k = key(s);
            if (k.contains("elytra")) return 100;
            if (k.contains("netherite")) return 7;
            if (k.contains("diamond")) return 6;
            if (k.contains("iron")) return 5;
            if (k.contains("copper")) return 4;
            if (k.contains("chainmail")) return 4;
            if (k.contains("golden")) return 3;
            if (k.contains("turtle")) return 3;
            if (k.contains("leather")) return 2;
            return 0;
        }
        static int armorMenuSlot(EquipmentSlot es) {
            switch (es) {
                case HEAD: return 5;
                case CHEST: return 6;
                case LEGS: return 7;
                case FEET: return 8;
                default: return -1;
            }
        }
        public void tick(Minecraft mc) {
            if (cd > 0) { cd--; return; }
            LocalPlayer p = mc.player;
            int cid = p.inventoryMenu.containerId;
            for (int i = 0; i < 36; i++) {
                ItemStack s = p.getInventory().getItem(i);
                if (s.isEmpty()) continue;
                EquipmentSlot es = p.getEquipmentSlotForItem(s);
                if (es == null || es.getType() != EquipmentSlot.Type.HUMANOID_ARMOR) continue;
                int r = rank(s);
                if (r < 1) continue;
                ItemStack cur = p.getItemBySlot(es);
                int as = armorMenuSlot(es);
                if (as < 0) continue;
                if (cur.isEmpty()) {
                    click(mc, cid, menuSlot(i), 0, "QUICK_MOVE");
                    cd = 2; return;
                }
                if (r > rank(cur)) {
                    click(mc, cid, menuSlot(i), 0, "PICKUP");
                    click(mc, cid, as, 0, "PICKUP");
                    click(mc, cid, menuSlot(i), 0, "PICKUP");
                    cd = 4; return;
                }
            }
        }
    }

    static class AutoEat extends Module {
        boolean eating; int old = -1;
        AutoEat() { super("AutoEat", 14); }
        public void tick(Minecraft mc) {
            LocalPlayer p = mc.player;
            boolean need = p.getFoodData().getFoodLevel() <= (int) value || p.getHealth() <= 10f;
            if (need && !eating) {
                int s = hotbarSlot(p, st -> st.is(Items.GOLDEN_APPLE) || st.is(Items.ENCHANTED_GOLDEN_APPLE));
                if (s < 0) s = hotbarSlot(p, st -> st.has(DataComponents.FOOD));
                if (s >= 0) { old = p.getInventory().getSelectedSlot(); p.getInventory().setSelectedSlot(s); eating = true; }
            }
            if (eating) {
                if (p.getFoodData().getFoodLevel() >= 20 && p.getHealth() > 10f) stop(mc);
                else mc.options.keyUse.setDown(true);
            }
        }
        void stop(Minecraft mc) {
            mc.options.keyUse.setDown(false);
            if (old >= 0) mc.player.getInventory().setSelectedSlot(old);
            eating = false; old = -1;
        }
        public void onDisable(Minecraft mc) { if (eating) stop(mc); }
    }

    // =====================================================================
    // MOVEMENT
    // =====================================================================
    static class Sprint extends Module {
        Sprint() { super("Sprint", 0); }
        public void tick(Minecraft mc) {
            if (mc.options.keyUp.isDown() && !mc.player.horizontalCollision && !mc.player.isUsingItem())
                mc.player.setSprinting(true);
        }
    }

    static class Speed extends Module {
        Speed() { super("Speed", 1.18); }
        public void tick(Minecraft mc) {
            LocalPlayer p = mc.player;
            if (!p.onGround() || !(mc.options.keyUp.isDown() || mc.options.keyLeft.isDown()
                || mc.options.keyRight.isDown() || mc.options.keyDown.isDown())) return;
            Vec3 d = p.getDeltaMovement();
            p.setDeltaMovement(d.x * value, d.y, d.z * value);
        }
    }

    static class Bhop extends Module {
        Bhop() { super("Bhop", 0); }
        public void tick(Minecraft mc) {
            LocalPlayer p = mc.player;
            if (p.onGround() && mc.options.keyUp.isDown() && !p.isInWater()) {
                Vec3 d = p.getDeltaMovement();
                p.setDeltaMovement(d.x, 0.42, d.z);
            }
        }
    }

    static class Flight extends Module {
        int t;
        Flight() { super("Flight", 0.6); }
        public void tick(Minecraft mc) {
            LocalPlayer p = mc.player;
            double y = 0;
            if (mc.options.keyJump.isDown()) y = value * 0.5;
            else if (mc.options.keyShift.isDown()) y = -value * 0.5;
            if (++t % 20 == 0 && y == 0) y = -0.04; // small drop so the server doesn't flag hover
            Vec3 look = Vec3.directionFromRotation(0, p.getYRot());
            Vec3 right = Vec3.directionFromRotation(0, p.getYRot() + 90);
            double mx = 0, mz = 0;
            if (mc.options.keyUp.isDown()) { mx += look.x; mz += look.z; }
            if (mc.options.keyDown.isDown()) { mx -= look.x; mz -= look.z; }
            if (mc.options.keyRight.isDown()) { mx += right.x; mz += right.z; }
            if (mc.options.keyLeft.isDown()) { mx -= right.x; mz -= right.z; }
            double len = Math.hypot(mx, mz);
            if (len > 0) { mx = mx / len * value; mz = mz / len * value; }
            p.setDeltaMovement(mx, y, mz);
            p.fallDistance = 0;
        }
    }

    static class NoFall extends Module {
        NoFall() { super("NoFall", 2.5); }
        public void tick(Minecraft mc) {
            if (mc.player.fallDistance > value && !mc.player.isFallFlying())
                mc.player.connection.send(new ServerboundMovePlayerPacket.StatusOnly(true, mc.player.horizontalCollision));
        }
    }

    static class Step extends Module {
        Step() { super("Step", 1.0); }
        public void tick(Minecraft mc) {
            var a = mc.player.getAttribute(Attributes.STEP_HEIGHT);
            if (a != null && a.getBaseValue() != value) a.setBaseValue(value);
        }
        public void onDisable(Minecraft mc) {
            if (mc.player == null) return;
            var a = mc.player.getAttribute(Attributes.STEP_HEIGHT);
            if (a != null) a.setBaseValue(0.6);
        }
    }

    static class Jesus extends Module {
        Jesus() { super("Jesus", 0.11); }
        public void tick(Minecraft mc) {
            LocalPlayer p = mc.player;
            if ((p.isInWater() || p.isInLava()) && !mc.options.keyShift.isDown()) {
                Vec3 d = p.getDeltaMovement();
                p.setDeltaMovement(d.x, mc.options.keyJump.isDown() ? 0.3 : value, d.z);
            }
        }
    }

    static class AutoWalk extends Module {
        AutoWalk() { super("AutoWalk", 0); }
        public void tick(Minecraft mc) { mc.options.keyUp.setDown(true); }
        public void onDisable(Minecraft mc) { mc.options.keyUp.setDown(false); }
    }

    static class AutoStrafe extends Module {
        boolean dir, active; int t;
        AutoStrafe() { super("AutoStrafe", 5.0); }
        public void tick(Minecraft mc) {
            AbstractClientPlayer tg = nearest(mc, value, 360);
            if (tg == null) { release(mc); return; }
            if (--t <= 0) { dir = !dir; t = 8 + (int) (Math.random() * 12); }
            mc.options.keyLeft.setDown(dir);
            mc.options.keyRight.setDown(!dir);
            active = true;
        }
        void release(Minecraft mc) {
            if (active) { mc.options.keyLeft.setDown(false); mc.options.keyRight.setDown(false); active = false; }
        }
        public void onDisable(Minecraft mc) { release(mc); }
    }

    // Keeps walking speed while eating / blocking / drawing a bow
    static class NoSlow extends Module {
        NoSlow() { super("NoSlow", 0.2158); }
        public void tick(Minecraft mc) {
            LocalPlayer p = mc.player;
            if (!p.isUsingItem() || p.isPassenger()) return;
            if (!(mc.options.keyUp.isDown() || mc.options.keyDown.isDown()
                || mc.options.keyLeft.isDown() || mc.options.keyRight.isDown())) return;
            Vec3 d = p.getDeltaMovement();
            double h = Math.hypot(d.x, d.z);
            if (h > 0.0005 && h < value) {
                double k = value / h;
                p.setDeltaMovement(d.x * k, d.y, d.z * k);
            }
        }
    }

    // =====================================================================
    // VISUAL
    // =====================================================================
    static class FullBright extends Module {
        FullBright() { super("FullBright", 0); }
        public void tick(Minecraft mc) {
            mc.player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 400, 0, false, false));
        }
        public void onDisable(Minecraft mc) {
            if (mc.player != null) mc.player.removeEffect(MobEffects.NIGHT_VISION);
        }
    }

    static class ESP extends Module {
        ESP() { super("ESP", 0); }
        public void tick(Minecraft mc) {
            for (AbstractClientPlayer o : mc.level.players()) if (o != mc.player) o.setGlowingTag(true);
        }
        public void onDisable(Minecraft mc) {
            if (mc.level == null) return;
            for (AbstractClientPlayer o : mc.level.players()) o.setGlowingTag(false);
        }
    }

    // =====================================================================
    // UTILITY
    // =====================================================================
    static class Scaffold extends Module {
        Scaffold() { super("Scaffold", 0); }
        public void tick(Minecraft mc) {
            LocalPlayer p = mc.player;
            BlockPos pos = p.blockPosition().below();
            if (!mc.level.getBlockState(pos).isAir()) return;
            int slot = hotbarSlot(p, s -> s.getItem() instanceof BlockItem);
            if (slot < 0) return;
            p.getInventory().setSelectedSlot(slot);
            for (Direction d : Direction.values()) {
                BlockPos n = pos.relative(d);
                if (mc.level.getBlockState(n).isAir()) continue;
                Vec3 loc = Vec3.atCenterOf(n).relative(d.getOpposite(), 0.5);
                BlockHitResult hit = new BlockHitResult(loc, d.getOpposite(), n, false);
                mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, hit);
                p.swing(InteractionHand.MAIN_HAND);
                break;
            }
        }
    }

    // takes everything out of an open chest / barrel / shulker box, one stack per step
    static class ChestStealer extends Module {
        int t;
        ChestStealer() { super("ChestStealer", 2); }
        public void tick(Minecraft mc) {
            AbstractContainerMenu menu = mc.player.containerMenu;
            if (!(menu instanceof ChestMenu) && !(menu instanceof ShulkerBoxMenu)) return;
            if (++t < value) return;
            t = 0;
            int n = menu.slots.size() - 36;
            for (int i = 0; i < n; i++) {
                if (menu.getSlot(i).hasItem()) {
                    click(mc, menu.containerId, i, 0, "QUICK_MOVE");
                    return;
                }
            }
        }
    }

    static class AutoRespawn extends Module {
        AutoRespawn() { super("AutoRespawn", 0); }
        public void tick(Minecraft mc) { if (mc.player.isDeadOrDying()) mc.player.respawn(); }
    }

    // Moves wanted items from the inventory to the hotbar slot you chose: /aim slot <1-9> <item>
    static class SlotManager extends Module {
        int cd;
        SlotManager() { super("SlotManager", 0); }
        public void tick(Minecraft mc) {
            if (cd > 0) { cd--; return; }
            LocalPlayer p = mc.player;
            for (int i = 0; i < 9; i++) {
                String want = slots[i];
                if (want == null) continue;
                if (key(p.getInventory().getItem(i)).equals(want)) continue;
                for (int j = 9; j < 36; j++) {
                    if (key(p.getInventory().getItem(j)).equals(want)) {
                        click(mc, p.inventoryMenu.containerId, j, i, "SWAP");
                        cd = 2;
                        return;
                    }
                }
            }
        }
    }

    // =====================================================================
    // SHULKER PEEK: shows contents + every enchantment level (even 255) in chat, without placing the box
    // =====================================================================
    static class ShulkerPeek extends Module {
        final Set<String> seen = new HashSet<>();
        ShulkerPeek() { super("ShulkerPeek", 0); }
        public void tick(Minecraft mc) {
            Set<String> now = new HashSet<>();
            for (Object[] e : collect(mc)) {
                String where = (String) e[0];
                ItemStack s = (ItemStack) e[1];
                ItemContainerContents c = s.get(DataComponents.CONTAINER);
                String k = where + "|" + (c == null ? 0 : c.hashCode());
                now.add(k);
                if (!seen.contains(k)) printShulker(mc, where, s);
            }
            seen.clear();
            seen.addAll(now);
        }
        public void onEnable(Minecraft mc) { seen.clear(); }
    }

    static boolean isShulker(ItemStack s) { return !s.isEmpty() && key(s).endsWith("shulker_box"); }

    /** Every shulker box you can see: your inventory + any open chest / shop / ender chest window. */
    static List<Object[]> collect(Minecraft mc) {
        List<Object[]> out = new ArrayList<>();
        LocalPlayer p = mc.player;
        for (int i = 0; i < 36; i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (isShulker(s)) out.add(new Object[]{"inventory slot " + i, s});
        }
        AbstractContainerMenu menu = p.containerMenu;
        if (menu != null && menu != p.inventoryMenu) {
            int n = menu.slots.size() - 36;
            for (int i = 0; i < n; i++) {
                ItemStack s = menu.getSlot(i).getItem();
                if (isShulker(s)) out.add(new Object[]{"open container slot " + i, s});
            }
        }
        return out;
    }

    public static void peekAll(Minecraft mc) {
        if (mc.player == null) return;
        List<Object[]> l = collect(mc);
        if (l.isEmpty()) { say(mc, "AIM: no shulker box visible (inventory or open container)"); return; }
        for (Object[] e : l) printShulker(mc, (String) e[0], (ItemStack) e[1]);
    }

    static void printShulker(Minecraft mc, String where, ItemStack box) {
        String title = key(box).replace("minecraft:", "");
        ItemContainerContents c = box.get(DataComponents.CONTAINER);
        if (c == null) { say(mc, "[AIM] " + title + " (" + where + ") : empty"); return; }
        NonNullList<ItemStack> list = NonNullList.withSize(27, ItemStack.EMPTY);
        c.copyInto(list);
        int n = 0;
        for (ItemStack s : list) if (!s.isEmpty()) n++;
        say(mc, "[AIM] " + title + " (" + where + ") : " + n + " stacks");
        for (ItemStack s : list) if (!s.isEmpty()) say(mc, "  - " + describe(s));
    }

    static String describe(ItemStack s) {
        StringBuilder sb = new StringBuilder();
        sb.append(s.getCount()).append("x ").append(key(s).replace("minecraft:", ""));
        if (s.has(DataComponents.CUSTOM_NAME)) sb.append(" \"").append(s.getHoverName().getString()).append("\"");
        ItemEnchantments en = s.get(DataComponents.ENCHANTMENTS);
        if (en != null && !en.isEmpty()) {
            sb.append("  {");
            boolean first = true;
            for (var e : en.entrySet()) {
                if (!first) sb.append(", ");
                first = false;
                sb.append(e.getKey().getRegisteredName().replace("minecraft:", "")).append(' ').append(e.getIntValue());
            }
            sb.append("}");
        }
        ItemEnchantments st = s.get(DataComponents.STORED_ENCHANTMENTS);
        if (st != null && !st.isEmpty()) {
            sb.append("  book{");
            boolean first = true;
            for (var e : st.entrySet()) {
                if (!first) sb.append(", ");
                first = false;
                sb.append(e.getKey().getRegisteredName().replace("minecraft:", "")).append(' ').append(e.getIntValue());
            }
            sb.append("}");
        }
        if (s.getMaxDamage() > 0 && s.getDamageValue() > 0)
            sb.append("  dura ").append(s.getMaxDamage() - s.getDamageValue()).append('/').append(s.getMaxDamage());
        if (isShulker(s)) sb.append("  (nested shulker)");
        return sb.toString();
    }

    // =====================================================================
    // TELEPORT TRICKS
    // =====================================================================
    static void path(LocalPlayer p, Vec3 a, Vec3 b, boolean groundAtEnd) {
        double d = a.distanceTo(b);
        int n = Math.max(1, (int) Math.ceil(d / 8.0));
        for (int i = 1; i <= n; i++) {
            double f = Math.min(1.0, (i * 8.0) / Math.max(d, 0.0001));
            Vec3 q = a.lerp(b, f);
            p.connection.send(new ServerboundMovePlayerPacket.Pos(q.x, q.y, q.z, i == n && groundAtEnd, false));
        }
    }

    static Vec3 behind(Player t) {
        Vec3 face = Vec3.directionFromRotation(0, t.getYRot());
        return new Vec3(t.getX() - face.x * 1.3, t.getY(), t.getZ() - face.z * 1.3);
    }

    // Sends you "behind" the enemy for a moment, hits, and returns you to the real position
    static class BackStab extends Module {
        BackStab() { super("BackStab", 7.0); }
        public void tick(Minecraft mc) {
            LocalPlayer p = mc.player;
            if (!ready(p)) return;
            AbstractClientPlayer t = nearest(mc, value, 360);
            if (t == null || p.distanceTo(t) < 3.0) return;
            Vec3 orig = p.position();
            Vec3 dest = behind(t);
            path(p, orig, dest, true);
            attack(mc, t);
            path(p, dest, orig, p.onGround());
        }
    }

    // /aim target <name> ; then every click hits him from any distance (needs a lenient server)
    static class TargetStrike extends Module {
        TargetStrike() { super("TargetStrike", 120); }
        public void tick(Minecraft mc) {
            if (targetName == null || !mc.options.keyAttack.isDown()) return;
            LocalPlayer p = mc.player;
            if (!ready(p)) return;
            AbstractClientPlayer t = null;
            for (AbstractClientPlayer o : mc.level.players())
                if (o != p && o.getName().getString().equalsIgnoreCase(targetName)) t = o;
            if (t == null || !t.isAlive() || p.distanceTo(t) > value) return;
            Vec3 orig = p.position();
            Vec3 dest = behind(t);
            path(p, orig, dest, true);
            attack(mc, t);
            path(p, dest, orig, p.onGround());
        }
    }
}

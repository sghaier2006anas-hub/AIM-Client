package aim;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.stream.Collectors;

public class AimClient implements ClientModInitializer {
    public static KeyMapping guiKey;

    @Override
    public void onInitializeClient() {
        Modules.init();

        // Right Shift opens the GUI (rebindable in Options > Controls)
        KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("aim", "aim_client"));
        InputConstants.Type type;
        try { type = InputConstants.Type.valueOf("KEYBOARD"); }
        catch (IllegalArgumentException e) { type = InputConstants.Type.valueOf("KEYSYM"); }
        guiKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.aim.gui", type, 344, cat));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (mc.player == null || mc.level == null) return;
            while (guiKey.consumeClick()) Modules.openScreen(mc, new AimScreen());
            if (Modules.openGui) { Modules.openGui = false; Modules.openScreen(mc, new AimScreen()); }
            for (Module m : Modules.ALL) if (m.enabled) m.tick(mc);
        });

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            dispatcher.register(ClientCommandManager.literal("aim")
                .then(ClientCommandManager.literal("gui").executes(c -> { Modules.openGui = true; return 1; }))
                .then(ClientCommandManager.literal("list").executes(c -> {
                    String s = Modules.ALL.stream()
                        .map(m -> (m.enabled ? "[ON] " : "[off] ") + m.name)
                        .collect(Collectors.joining(", "));
                    c.getSource().sendFeedback(Component.literal("AIM: " + s));
                    return 1;
                }))
                .then(ClientCommandManager.literal("toggle")
                    .then(ClientCommandManager.argument("module", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(Modules.ALL.stream().map(m -> m.name), b))
                        .executes(c -> {
                            Module m = Modules.find(StringArgumentType.getString(c, "module"));
                            if (m == null) { c.getSource().sendFeedback(Component.literal("AIM: unknown module")); return 0; }
                            m.toggle();
                            c.getSource().sendFeedback(Component.literal("AIM " + m.name + (m.enabled ? " ON" : " OFF")));
                            return 1;
                        })))
                .then(ClientCommandManager.literal("value")
                    .then(ClientCommandManager.argument("module", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(Modules.ALL.stream().map(m -> m.name), b))
                        .then(ClientCommandManager.argument("v", DoubleArgumentType.doubleArg())
                            .executes(c -> {
                                Module m = Modules.find(StringArgumentType.getString(c, "module"));
                                if (m == null) { c.getSource().sendFeedback(Component.literal("AIM: unknown module")); return 0; }
                                m.value = DoubleArgumentType.getDouble(c, "v");
                                c.getSource().sendFeedback(Component.literal("AIM " + m.name + " value = " + m.value));
                                return 1;
                            }))))
                .then(ClientCommandManager.literal("slot")
                    .then(ClientCommandManager.argument("n", IntegerArgumentType.integer(1, 9))
                        .then(ClientCommandManager.argument("item", StringArgumentType.word())
                            .executes(c -> {
                                int n = IntegerArgumentType.getInteger(c, "n");
                                String it = StringArgumentType.getString(c, "item");
                                Modules.slots[n - 1] = it.equalsIgnoreCase("clear") ? null : (it.contains(":") ? it : "minecraft:" + it);
                                c.getSource().sendFeedback(Component.literal("AIM slot " + n + " = " + Modules.slots[n - 1]));
                                return 1;
                            }))))
                .then(ClientCommandManager.literal("target")
                    .then(ClientCommandManager.argument("name", StringArgumentType.word())
                        .executes(c -> {
                            Modules.targetName = StringArgumentType.getString(c, "name");
                            c.getSource().sendFeedback(Component.literal("AIM target = " + Modules.targetName));
                            return 1;
                        })))
                .then(ClientCommandManager.literal("peek").executes(c -> {
                    Modules.peekAll(net.minecraft.client.Minecraft.getInstance());
                    return 1;
                }))
                .then(ClientCommandManager.literal("off").executes(c -> {
                    var mc = net.minecraft.client.Minecraft.getInstance();
                    for (Module m : Modules.ALL) if (m.enabled) { m.enabled = false; m.onDisable(mc); }
                    c.getSource().sendFeedback(Component.literal("AIM: all modules off"));
                    return 1;
                })));
        });
    }
}

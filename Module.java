package aim;

import net.minecraft.client.Minecraft;

public abstract class Module {
    public final String name;
    public boolean enabled;
    public double value;

    protected Module(String name, double value) { this.name = name; this.value = value; }

    public void tick(Minecraft mc) {}
    public void onEnable(Minecraft mc) {}
    public void onDisable(Minecraft mc) {}

    public void toggle() {
        enabled = !enabled;
        Minecraft mc = Minecraft.getInstance();
        if (enabled) onEnable(mc); else onDisable(mc);
    }
}

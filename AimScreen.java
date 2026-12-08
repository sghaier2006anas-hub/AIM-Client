package aim;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class AimScreen extends Screen {
    public AimScreen() { super(Component.literal("AIM Client")); }

    static String label(Module m) {
        String v = m.value == 0 ? "" : " " + (Math.round(m.value * 100) / 100.0);
        return m.name + v + (m.enabled ? "  [ON]" : "");
    }

    static void step(Module m, int dir) {
        double s = m.value <= 0.5 ? 0.01 : (m.value <= 2 ? 0.1 : (m.value <= 20 ? 0.5 : 5));
        m.value = Math.max(0, Math.round((m.value + dir * s) * 100) / 100.0);
    }

    @Override
    protected void init() {
        int cols = 3, bw = 120, sw = 18, gap = 8, rowH = 22;
        int cw = bw + 2 * sw + 4;
        int total = cols * cw + (cols - 1) * gap;
        int x0 = (this.width - total) / 2;
        int rows = (int) Math.ceil(Modules.ALL.size() / (double) cols);
        int y0 = Math.max(34, (this.height - rows * rowH) / 2);

        Button header = Button.builder(Component.literal("AIM Client   |   /aim target <name>   |   - / + = value"), b -> {})
            .bounds(x0, y0 - 28, total, 20).build();
        header.active = false;
        this.addRenderableWidget(header);

        for (int i = 0; i < Modules.ALL.size(); i++) {
            Module m = Modules.ALL.get(i);
            int col = i / rows, row = i % rows;
            int x = x0 + col * (cw + gap);
            int y = y0 + row * rowH;
            Button t = Button.builder(Component.literal(label(m)), b -> {
                m.toggle();
                b.setMessage(Component.literal(label(m)));
            }).bounds(x, y, bw, 20).build();
            Button minus = Button.builder(Component.literal("-"), b -> {
                step(m, -1);
                t.setMessage(Component.literal(label(m)));
            }).bounds(x + bw + 2, y, sw, 20).build();
            Button plus = Button.builder(Component.literal("+"), b -> {
                step(m, 1);
                t.setMessage(Component.literal(label(m)));
            }).bounds(x + bw + 2 + sw, y, sw, 20).build();
            if (m.value == 0) { minus.active = false; plus.active = false; }
            this.addRenderableWidget(t);
            this.addRenderableWidget(minus);
            this.addRenderableWidget(plus);
        }
    }
}

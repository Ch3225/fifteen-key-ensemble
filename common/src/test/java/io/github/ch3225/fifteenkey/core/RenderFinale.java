package io.github.ch3225.fifteenkey.core;

import java.io.File;

/** 曲终三档特效的离线预览：每一档逐帧画成 PNG。用法：RenderFinale <输出目录> [bright] */
public final class RenderFinale {
    private RenderFinale() {
    }

    public static void main(String[] args) {
        String out = args[0];
        boolean bright = args.length > 1 && args[1].equals("bright");
        int fps = 30;
        KeysScene scene = new KeysScene(640, 360, 60);
        Mesh m = new Mesh();
        KeyEffects.Place place = scene.place();
        double pitch = (place.x(1) - place.x(0)) / scene.size();
        String[] label = {"", "80%", "95%", "100%"};
        for (int tier = 1; tier <= 3; tier++) {
            KeyEffects fx = new KeyEffects(15);
            fx.layout(pitch, scene.corner() / scene.size());
            OfflineCanvas c = new OfflineCanvas(640, 360, 2);
            new File(out + "/tier" + tier).mkdirs();
            double[] sound = {0, 4.8, 4.8, 5.6}; // 这一档的音效多长
            int frames = (int) Math.round((sound[tier] + 0.3 + 0.5) * fps);
            for (int f = 0; f < frames; f++) {
                if (f == 9) { // 前 0.3 秒是平常的样子
                    fx.finale(tier);
                }
                fx.tick(1.0 / fps);
                if (bright) {
                    c.clear(0xFF9DB8D8);
                } else {
                    KeysScene.background(c);
                }
                scene.drawKeys(m, null, null, c.pixel());
                m.flush(c, false);
                fx.renderFinale(c, m, place, scene.half(), scene.corner(), scene.rim());
                for (int k = 0; k < 15; k++) { // 键上的数字，看看光会不会盖住字
                    String s = String.valueOf(k % 7 + 1);
                    c.text(s, (int) Math.round(place.x(k)) - c.textWidth(s) / 2, (int) Math.round(place.y(k)) - 4, 0xFFFFFFFF);
                }
                fx.renderHits(c, m, place, scene.size());
                c.text(label[tier], 16, 14, 0xFFFFFFFF);
                c.save(String.format("%s/tier%d/f%03d.png", out, tier, f));
            }
            System.out.println("tier " + tier + ": " + frames + " frames");
        }
    }
}

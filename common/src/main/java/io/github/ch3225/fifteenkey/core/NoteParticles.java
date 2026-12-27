package io.github.ch3225.fifteenkey.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * 按键时在按钮周围漂浮的音符粒子。按住时一直存在，松开后按按住时长淡出。
 */
final class NoteParticles {
    private static final float MAX_DISTANCE = 20f;

    private final List<Particle> particles = new ArrayList<>();
    private final Map<Integer, Long> pressTime = new HashMap<>();
    private final Set<Integer> active = new HashSet<>();
    private final Random random = new Random();
    private boolean hasSpecial;

    void press(int buttonId, float centerX, float centerY) {
        if (!active.add(buttonId)) {
            return;
        }
        pressTime.put(buttonId, System.currentTimeMillis());
        int count = 3 + random.nextInt(4);
        for (int i = 0; i < count; i++) {
            int texture;
            if (!hasSpecial && random.nextFloat() < 0.3f) {
                texture = KeyboardTheme.PARTICLE_SPECIAL_MIN
                        + random.nextInt(KeyboardTheme.PARTICLE_SPECIAL_MAX - KeyboardTheme.PARTICLE_SPECIAL_MIN + 1);
                hasSpecial = true;
            } else {
                texture = 1 + random.nextInt(KeyboardTheme.PARTICLE_NORMAL_MAX);
            }
            particles.add(new Particle(buttonId, centerX, centerY, texture));
        }
    }

    void release(int buttonId) {
        active.remove(buttonId);
        Long start = pressTime.remove(buttonId);
        if (start == null) {
            return;
        }
        float held = (System.currentTimeMillis() - start) / 1000f;
        float remaining = 0.4f + held * 0.1f;
        for (Particle p : particles) {
            if (p.buttonId == buttonId) {
                p.lifetime = remaining;
                p.initialLifetime = remaining;
            }
        }
    }

    void clear() {
        particles.clear();
        pressTime.clear();
        active.clear();
        hasSpecial = false;
    }

    void update(float dt) {
        boolean special = false;
        Iterator<Particle> it = particles.iterator();
        while (it.hasNext()) {
            Particle p = it.next();
            if (!p.update(dt)) {
                it.remove();
            } else if (p.texture >= KeyboardTheme.PARTICLE_SPECIAL_MIN) {
                special = true;
            }
        }
        hasSpecial = special;
    }

    void render(UiCanvas canvas) {
        for (Particle p : particles) {
            int size = Math.round(p.size);
            canvas.texture(KeyboardTheme.particle(p.texture), Math.round(p.x - p.size / 2), Math.round(p.y - p.size / 2),
                    size, size, p.alpha());
        }
    }

    private final class Particle {
        final int buttonId;
        final int texture;
        final float centerX;
        final float centerY;
        final float size;
        float x;
        float y;
        float vx;
        float vy;
        /** 按住期间不衰减；松开时由 release() 设定真实寿命。 */
        float lifetime = Float.POSITIVE_INFINITY;
        float initialLifetime = Float.POSITIVE_INFINITY;

        Particle(int buttonId, float centerX, float centerY, int texture) {
            this.buttonId = buttonId;
            this.centerX = centerX;
            this.centerY = centerY;
            this.texture = texture;
            this.size = 5 + random.nextFloat() * 5;
            float offset = 5 + random.nextFloat() * 15;
            float angle = random.nextFloat() * (float) (Math.PI * 2);
            this.x = centerX + (float) Math.cos(angle) * offset;
            this.y = centerY + (float) Math.sin(angle) * offset;
            this.vx = (random.nextFloat() - 0.5f) * 2f;
            this.vy = (random.nextFloat() - 0.5f) * 2f;
        }

        boolean update(float dt) {
            if (lifetime != Float.POSITIVE_INFINITY) {
                lifetime -= dt;
                if (lifetime <= 0) {
                    return false;
                }
            }
            x += vx * dt * 10;
            y += vy * dt * 10;
            float dx = x - centerX;
            float dy = y - centerY;
            float dist = (float) Math.sqrt(dx * dx + dy * dy);
            if (dist > MAX_DISTANCE) {
                x = centerX + dx / dist * MAX_DISTANCE;
                y = centerY + dy / dist * MAX_DISTANCE;
                vx = -vx * (0.8f + random.nextFloat() * 0.2f);
                vy = -vy * (0.8f + random.nextFloat() * 0.2f);
            }
            return true;
        }

        float alpha() {
            if (initialLifetime == Float.POSITIVE_INFINITY) {
                return 1f;
            }
            return Math.max(0f, Math.min(1f, lifetime / initialLifetime));
        }
    }
}

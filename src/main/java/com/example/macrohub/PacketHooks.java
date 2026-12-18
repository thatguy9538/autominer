package com.example.macrohub;

import net.minecraft.network.packet.Packet;
import net.minecraft.particle.ParticleEffect;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

/** Packet listeners for the V5 ports (particles the server spawns, packets we send). */
public final class PacketHooks {

    private PacketHooks() {
    }

    public interface ParticleListener {
        void onParticle(ParticleEffect type, double x, double y, double z);
    }

    public static final List<ParticleListener> PARTICLES = new CopyOnWriteArrayList<>();
    /** Return true to cancel the outgoing packet. */
    public static final List<Predicate<Packet<?>>> SEND = new CopyOnWriteArrayList<>();

    /** Title / subtitle text shown on screen (formatting stripped). */
    public static final List<java.util.function.Consumer<String>> TITLES = new CopyOnWriteArrayList<>();

    public static void title(String text) {
        for (java.util.function.Consumer<String> l : TITLES) {
            try {
                l.accept(text);
            } catch (Exception ignored) {
            }
        }
    }

    /** Single, motionless particles (count 1, no spread, no speed) - e.g. Precision Mining's target. */
    public static final List<ParticleListener> POINT_PARTICLES = new CopyOnWriteArrayList<>();

    /** Last 40 single motionless particles, for /macrohub debug. */
    public static final java.util.Deque<String> RECENT_POINTS = new java.util.concurrent.ConcurrentLinkedDeque<>();

    public static void pointParticle(ParticleEffect type, double x, double y, double z) {
        RECENT_POINTS.addLast(String.format(java.util.Locale.ROOT, "%tT %s at %.2f %.2f %.2f", System.currentTimeMillis(),
                net.minecraft.registry.Registries.PARTICLE_TYPE.getId(type.getType()), x, y, z));
        while (RECENT_POINTS.size() > 40) RECENT_POINTS.pollFirst();
        for (ParticleListener l : POINT_PARTICLES) {
            try {
                l.onParticle(type, x, y, z);
            } catch (Exception ignored) {
            }
        }
    }

    public static void particle(ParticleEffect type, double x, double y, double z) {
        for (ParticleListener l : PARTICLES) {
            try {
                l.onParticle(type, x, y, z);
            } catch (Exception ignored) {
            }
        }
    }

    public static boolean send(Packet<?> p) {
        boolean cancel = false;
        for (Predicate<Packet<?>> l : SEND) {
            try {
                cancel |= l.test(p);
            } catch (Exception ignored) {
            }
        }
        return cancel;
    }
}

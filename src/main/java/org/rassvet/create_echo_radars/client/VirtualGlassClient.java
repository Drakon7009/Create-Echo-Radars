package org.rassvet.create_echo_radars.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import org.rassvet.create_echo_radars.content.glass.SonarGlass;
import org.rassvet.create_echo_radars.content.glass.SonarGlassBlockEntity;
import org.rassvet.create_echo_radars.content.glass.VirtualGlassPayload;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;

/** Client-owned render anchors only. Never install a sonar BE into a chunk owned by Copycats. */
public final class VirtualGlassClient {
    private static final Map<Long, Entry> ENTRIES = new HashMap<>();
    private static final int MATERIAL_GRACE_TICKS = 40;
    private static final int CHUNK_CHECK_TICKS = 10;
    private static int checkIn = CHUNK_CHECK_TICKS;
    private static ClientLevel owner;
    private static boolean retryPending;

    private VirtualGlassClient() {}

    public static void accept(VirtualGlassPayload payload) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().location().equals(payload.dimension())) return;
        if (level != owner) {
            clear();
            owner = level;
        }
        long key = payload.anchor().asLong();
        if (payload.current().isEmpty()) {
            Entry old = ENTRIES.remove(key);
            if (old != null) old.detach();
            return;
        }
        Entry entry = ENTRIES.computeIfAbsent(key, ignored -> new Entry());
        entry.update = payload;
        entry.grace = MATERIAL_GRACE_TICKS;
        entry.bind(level);
        retryPending |= entry.display == null;
    }

    public static void tick(ClientTickEvent.Post event) {
        boolean checkChunks = --checkIn <= 0;
        if (!retryPending && !checkChunks) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (owner != null && owner != level) clear();
        if (checkChunks) {
            checkIn = CHUNK_CHECK_TICKS;
            if (level != null) SonarGlassOverlay.recheckChunks(level);
        }
        if (level == null || ENTRIES.isEmpty()) return;
        // A Copycat's own material packet can arrive just after the glass packet.
        retryPending = false;
        ENTRIES.values().removeIf(entry -> {
            if (entry.display != null) {
                // Changing the view radius or replacing a client cache slot can skip ChunkEvent.Unload.
                if (!checkChunks || entry.hasHost(level)) return false;
                entry.detach();
                return true;
            }
            entry.bind(level);
            if (entry.display != null) return false;
            if (--entry.grace <= 0) return true;
            retryPending = true;
            return false;
        });
    }

    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ClientLevel level) || level != owner) return;
        long chunk = event.getChunk().getPos().toLong();
        Minecraft.getInstance().execute(() -> {
            if (level != owner) return;
            ENTRIES.values().removeIf(entry -> {
                if (ChunkPos.asLong(entry.update.anchor()) != chunk) return false;
                entry.detach();
                return true;
            });
        });
    }

    public static void clear() {
        ENTRIES.values().forEach(Entry::detach);
        ENTRIES.clear();
        retryPending = false;
        owner = null;
    }

    private static final class Entry {
        private VirtualGlassPayload update;
        private SonarGlassBlockEntity display;
        private WeakReference<BlockEntity> host;
        private int grace;

        private boolean hasHost(ClientLevel level) {
            BlockEntity actual = host.get();
            return actual != null && !actual.isRemoved() && level.isLoaded(update.anchor())
                    && level.getBlockEntity(update.anchor()) == actual;
        }

        private void bind(ClientLevel level) {
            var pos = update.anchor();
            if (!level.isLoaded(pos) || SonarGlass.isGlass(level.getBlockState(pos))) {
                detach();
                return;
            }
            var material = SonarGlass.material(level, pos);
            BlockEntity actual = level.getBlockEntity(pos);
            if (material == null || actual == null || actual.isRemoved()) {
                detach();
                return;
            }
            if (display == null || display.getBlockState() != material || !host.refersTo(actual)) {
                detach();
                host = new WeakReference<>(actual);
                // BlockEntity validates the supplied state against its type, so use the applied glass,
                // not the outer Copycat state. Keep the actual position for geometry and Sable transforms.
                display = new SonarGlassBlockEntity(pos, material);
                display.setLevel(level);
                display.applyVirtualUpdate(update);
                SonarGlassOverlay.track(display);
            } else {
                display.applyVirtualUpdate(update);
            }
        }

        private void detach() {
            if (display == null) return;
            SonarGlassOverlay.untrack(display);
            display = null;
            host = null;
        }
    }
}

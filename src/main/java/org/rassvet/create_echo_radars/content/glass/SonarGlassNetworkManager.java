package org.rassvet.create_echo_radars.content.glass;

import com.happysg.radar.block.behavior.networks.NetworkData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.rassvet.create_echo_radars.content.sonar.SideScanGeometry.Emitters;
import org.rassvet.create_echo_radars.content.sonar.SonarType;
import org.rassvet.create_echo_radars.content.sonar.SonarBlockEntity;
import org.rassvet.create_echo_radars.content.sonar.SonarBlock;
import org.rassvet.create_echo_radars.content.summator.SonarSignalSummatorBlockEntity;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.Collections;
import java.util.WeakHashMap;
import org.jetbrains.annotations.Nullable;
import org.rassvet.create_echo_radars.content.summator.SummatorLinkRemap;

public final class SonarGlassNetworkManager {
    private static final long REMAP_RETENTION_TICKS = 200;
    private static final Map<ServerLevel, SonarGlassNetworkManager> INSTANCES = new WeakHashMap<>();
    private final Map<Long, State> states = new HashMap<>();
    private final Map<Long, Map<Long, VirtualGlassPayload>> virtualByChunk = new HashMap<>();
    private final Set<SonarSignalSummatorBlockEntity> summators =
            Collections.newSetFromMap(new WeakHashMap<>());
    private final Map<Long, SummatorLinkRemap.Move> glassMoves = new HashMap<>();
    private final Map<Long, SummatorLinkRemap.Move> filtererMoves = new HashMap<>();

    private SonarGlassNetworkManager() {}

    public static SonarGlassNetworkManager get(ServerLevel level) {
        synchronized (INSTANCES) {
            return INSTANCES.computeIfAbsent(level, ignored -> new SonarGlassNetworkManager());
        }
    }

    public static void unload(ServerLevel level) {
        synchronized (INSTANCES) {
            INSTANCES.remove(level);
        }
    }

    public void tick(ServerLevel level) {
        long now = level.getGameTime();
        pruneMoves(glassMoves, now);
        pruneMoves(filtererMoves, now);
        Map<Long, TreeMap<Long, SonarBlockEntity>> sourcesByDisplay = new HashMap<>();
        Map<Long, BlockEntity> displays = new HashMap<>();
        Map<SonarBlockEntity, Emitters> sides = new HashMap<>();
        NetworkData network = NetworkData.get(level);
        for (NetworkData.Group group : network.getGroupsByFiltererView().values()) {
            if (group.monitorEndpoints.isEmpty()) continue;
            var sonars = org.rassvet.create_echo_radars.compat.RadarsApi.sonars(level, group.key.filtererPos())
                    .stream().filter(sonar -> isLiveSource(level, sonar, sides)).toList();
            if (sonars.isEmpty()) continue;
            for (BlockPos endpoint : group.monitorEndpoints) {
                BlockEntity display = displayEntity(level, endpoint);
                if (display == null) continue;
                for (SonarBlockEntity sonar : sonars) addSource(sourcesByDisplay, displays, display, sonar);
            }
        }

        summators.removeIf(summator -> summator.isRemoved()
                || summator.getLevel() != level);
        applyMoves(now);
        for (SonarSignalSummatorBlockEntity summator : List.copyOf(summators)) {
            BlockPos target = summator.glassTarget();
            if (target == null || !summator.hasValidGlassTarget(level)) continue;
            BlockEntity display = level.getBlockEntity(target);
            if (display == null || display.isRemoved()) continue;
            for (SonarBlockEntity sonar : summator.linkedSonars(level)) {
                if (isLiveSource(level, sonar, sides)) {
                    addSource(sourcesByDisplay, displays, display, sonar);
                }
            }
        }

        for (Map.Entry<Long, TreeMap<Long, SonarBlockEntity>> entry
                : sourcesByDisplay.entrySet()) {
            long endpointKey = entry.getKey();
            BlockEntity display = displays.get(endpointKey);
            State state = states.computeIfAbsent(endpointKey,
                    ignored -> new State(now));
            BlockPos pos = display.getBlockPos();
            boolean replaced = state.host.get() != display;
            if (replaced) {
                state.host = new WeakReference<>(display);
                if (display instanceof SonarGlassBlockEntity) clearVirtual(level, pos);
            }
            if (replaced || state.disconnecting) {
                state.disconnecting = false;
                state.nextCycle = now;
            }
            if (!state.sourcePositions.equals(entry.getValue().keySet())) {
                state.sourcePositions = Set.copyOf(entry.getValue().keySet());
                state.nextCycle = now;
            }
            if (now >= state.nextCycle) {
                var sources = entry.getValue().values().stream()
                        .map(sonar -> SonarGlassState.from(sonar, sides.getOrDefault(sonar, Emitters.BOTH)));
                if (display instanceof SonarGlassBlockEntity glass) {
                    glass.acceptStates(sources.toList(), now);
                } else {
                    VirtualGlassPayload prior = replaced ? null : virtualDisplay(pos);
                    var current = sources.limit(VirtualGlassPayload.MAX_STATES).toList();
                    publish(level, new VirtualGlassPayload(level.dimension().location(), pos, now, -1,
                            current, prior == null ? List.of() : prior.current()));
                }
                state.nextCycle = now + SonarGlassAnimation.CYCLE_TICKS;
            } else if (!sides.isEmpty()) {
                // Crossing the waterline can flip faces every tick. Never restart the other
                // scanners' sweeps or retain a dry side for the rest of the 100-tick cycle.
                if (display instanceof SonarGlassBlockEntity glass) {
                    var current = glass.currentStates();
                    var updated = updateSides(current, entry.getValue().values(), sides);
                    if (updated != current) glass.updateEmitters(updated);
                } else {
                    var prior = virtualDisplay(pos);
                    if (prior == null) continue;
                    var updated = updateSides(prior.current(), entry.getValue().values(), sides);
                    if (updated != prior.current()) publish(level, new VirtualGlassPayload(
                            prior.dimension(), pos, prior.cycleStart(), -1, updated, prior.previous()));
                }
            }
        }

        Iterator<Map.Entry<Long, State>> iterator = states.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Long, State> entry = iterator.next();
            if (sourcesByDisplay.containsKey(entry.getKey())) continue;
            State state = entry.getValue();
            BlockPos pos = BlockPos.of(entry.getKey());
            BlockEntity display = displayEntity(level, pos);
            if (display == null || display != state.host.get()) {
                clearVirtual(level, pos);
                iterator.remove();
                continue;
            }
            if (!state.disconnecting) {
                state.disconnecting = true;
                state.disconnectStart = now;
                if (display instanceof SonarGlassBlockEntity glass) {
                    glass.beginDisconnect(now);
                } else {
                    VirtualGlassPayload prior = virtualDisplay(pos);
                    if (prior != null) publish(level, new VirtualGlassPayload(prior.dimension(), pos,
                            prior.cycleStart(), now, prior.current(), prior.previous()));
                }
            } else if (now - state.disconnectStart
                    >= SonarGlassAnimation.DISCONNECT_FADE_TICKS) {
                if (display instanceof SonarGlassBlockEntity glass) glass.clearState();
                else clearVirtual(level, pos);
                iterator.remove();
            }
        }
    }

    public void refreshNow(BlockPos endpoint, long now) {
        State state = states.get(endpoint.asLong());
        if (state != null) state.nextCycle = now;
    }

    public void onSonarRemoved(ServerLevel level, BlockPos sonarPos) {
        summators.removeIf(summator -> summator.isRemoved()
                || summator.getLevel() != level);
        for (SonarSignalSummatorBlockEntity summator : List.copyOf(summators)) {
            summator.onSonarRemoved(level, sonarPos);
        }
        long source = sonarPos.asLong();
        Iterator<Map.Entry<Long, State>> iterator = states.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Long, State> entry = iterator.next();
            State state = entry.getValue();
            if (!state.sourcePositions.contains(source)) continue;
            if (state.sourcePositions.size() > 1) {
                state.sourcePositions = state.sourcePositions.stream()
                        .filter(position -> position != source)
                        .collect(java.util.stream.Collectors.toUnmodifiableSet());
                state.nextCycle = level.getGameTime();
                continue;
            }
            BlockPos displayPos = BlockPos.of(entry.getKey());
            clearVirtual(level, displayPos);
            if (level.isLoaded(displayPos)
                    && level.getBlockEntity(displayPos) instanceof SonarGlassBlockEntity glass) {
                glass.clearState();
            }
            iterator.remove();
        }
    }

    public void registerSummator(SonarSignalSummatorBlockEntity summator) {
        summators.add(summator);
    }

    public void unregisterSummator(SonarSignalSummatorBlockEntity summator) {
        summators.remove(summator);
    }

    public void remapGlassTarget(BlockPos oldPos, BlockPos newPos, long now) {
        recordMove(glassMoves, oldPos, newPos, now);
    }

    public void remapFilterer(BlockPos oldPos, BlockPos newPos, long now) {
        recordMove(filtererMoves, oldPos, newPos, now);
    }

    private void applyMoves(long now) {
        for (SonarSignalSummatorBlockEntity summator : List.copyOf(summators)) {
            summator.applyPositionRemaps(glassMoves, filtererMoves, now);
        }
    }

    private static void recordMove(Map<Long, SummatorLinkRemap.Move> moves,
                                   BlockPos oldPos, BlockPos newPos, long now) {
        if (oldPos.equals(newPos)) return;
        moves.put(oldPos.asLong(), new SummatorLinkRemap.Move(
                newPos.asLong(), now, now + REMAP_RETENTION_TICKS));
    }

    private static void pruneMoves(Map<Long, SummatorLinkRemap.Move> moves,
                                   long now) {
        moves.values().removeIf(move -> move.expiresAt() < now);
    }

    public static @Nullable BlockPos canonicalDisplayPosition(
            ServerLevel level, BlockPos target) {
        if (!SonarGlass.isGlass(level, target)) return null;
        if (level.getBlockEntity(target) instanceof SonarGlassBlockEntity) {
            return target.immutable();
        }
        BlockPos best = null;
        long bestDistance = Long.MAX_VALUE;
        for (BlockPos pos : SonarGlassNetwork.find(level, target).blocks()) {
            if (!(level.getBlockEntity(pos) instanceof SonarGlassBlockEntity)) continue;
            long dx = (long) pos.getX() - target.getX();
            long dy = (long) pos.getY() - target.getY();
            long dz = (long) pos.getZ() - target.getZ();
            long distance = dx * dx + dy * dy + dz * dz;
            if (distance < bestDistance
                    || distance == bestDistance && (best == null
                    || pos.asLong() < best.asLong())) {
                best = pos.immutable();
                bestDistance = distance;
            }
        }
        return best == null ? target.immutable() : best;
    }

    private static void addSource(
            Map<Long, TreeMap<Long, SonarBlockEntity>> sourcesByDisplay,
            Map<Long, BlockEntity> displays,
            BlockEntity display, SonarBlockEntity sonar) {
        long displayKey = display.getBlockPos().asLong();
        displays.put(displayKey, display);
        sourcesByDisplay.computeIfAbsent(displayKey, ignored -> new TreeMap<>())
                .put(sonar.getBlockPos().asLong(), sonar);
    }

    private static boolean isLiveSource(ServerLevel level, SonarBlockEntity sonar,
                                        Map<SonarBlockEntity, Emitters> sides) {
        if (sonar.isRemoved() || sonar.getLevel() != level || !level.isLoaded(sonar.getBlockPos())
                || !(level.getBlockState(sonar.getBlockPos()).getBlock() instanceof SonarBlock))
            return false;
        if (sonar.getSonarType() != SonarType.SIDE_SCAN_D) return sonar.isEmitterSubmerged();
        return sides.computeIfAbsent(sonar, SonarBlockEntity::activeSideEmitters) != Emitters.NONE;
    }

    // Both lists use the same source-position order. A virtual display may have hit MAX_STATES.
    private static List<SonarGlassState> updateSides(List<SonarGlassState> current,
            Iterable<SonarBlockEntity> sources, Map<SonarBlockEntity, Emitters> sides) {
        List<SonarGlassState> changed = null;
        int index = 0;
        for (var sonar : sources) {
            if (index >= current.size()) break;
            var old = current.get(index);
            if (old.sonarType() == SonarType.SIDE_SCAN_D) {
                var mask = sides.get(sonar);
                if (mask != null && mask != old.sideEmitters()) {
                    if (changed == null) changed = new ArrayList<>(current);
                    changed.set(index, old.withEmitters(mask));
                }
            }
            index++;
        }
        return changed == null ? current : changed;
    }

    private static @Nullable BlockEntity displayEntity(
            ServerLevel level, BlockPos endpoint) {
        // The link stays on the clicked part; the client builds the connected aperture.
        // Resolving one host must not load a neighbouring chunk or flood-fill a window every tick.
        if (!SonarGlass.isGlass(level, endpoint)) return null;
        BlockEntity host = level.getBlockEntity(endpoint);
        return host == null || host.isRemoved() ? null : host;
    }

    @Nullable VirtualGlassPayload virtualDisplay(BlockPos pos) {
        var chunk = virtualByChunk.get(ChunkPos.asLong(pos));
        return chunk == null ? null : chunk.get(pos.asLong());
    }

    private void publish(ServerLevel level, VirtualGlassPayload payload) {
        virtualByChunk.computeIfAbsent(ChunkPos.asLong(payload.anchor()), ignored -> new HashMap<>())
                .put(payload.anchor().asLong(), payload);
        broadcast(level, payload);
    }

    private void clearVirtual(ServerLevel level, BlockPos pos) {
        long key = ChunkPos.asLong(pos);
        var chunk = virtualByChunk.get(key);
        if (chunk == null || chunk.remove(pos.asLong()) == null) return;
        if (chunk.isEmpty()) virtualByChunk.remove(key);
        broadcast(level, new VirtualGlassPayload(level.dimension().location(), pos, 0, -1, List.of(), List.of()));
    }

    private static void broadcast(ServerLevel level, VirtualGlassPayload payload) {
        if (level.players().isEmpty()) return;
        for (var player : level.getChunkSource().chunkMap.getPlayers(new ChunkPos(payload.anchor()), false)) {
            send(player, payload);
        }
    }

    private static void send(ServerPlayer player, VirtualGlassPayload payload) {
        if (player.connection.hasChannel(VirtualGlassPayload.TYPE)) PacketDistributor.sendToPlayer(player, payload);
    }

    /** Sent runs after the actual chunk packet, unlike Watch. No new scan or cycle is needed for a late joiner. */
    public static void onChunkSent(ChunkWatchEvent.Sent event) {
        var chunk = get(event.getLevel()).virtualByChunk.get(event.getPos().toLong());
        if (chunk == null) return;
        for (VirtualGlassPayload payload : chunk.values()) send(event.getPlayer(), payload);
    }

    private static final class State {
        private long nextCycle;
        private long disconnectStart;
        private boolean disconnecting;
        private WeakReference<BlockEntity> host = new WeakReference<>(null);
        private Set<Long> sourcePositions = Set.of();

        private State(long nextCycle) { this.nextCycle = nextCycle; }
    }
}

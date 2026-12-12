package dev.pulsemc.pulse.network;

import dev.pulsemc.pulse.ConfigManager;
import dev.pulsemc.pulse.api.enums.FlushReason;
import dev.pulsemc.pulse.api.events.optimization.PulseChunkOptimizationEvent;
import dev.pulsemc.pulse.api.events.network.PulsePacketSendEvent;
import dev.pulsemc.pulse.api.network.NetworkBuffer;
import dev.pulsemc.pulse.metrics.Metrics;
import io.netty.channel.ChannelFutureListener;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.bukkit.Bukkit;
import org.jspecify.annotations.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

public class PulseBuffer implements NetworkBuffer {
    private final ServerCommonPacketListenerImpl listener;
    private final AtomicInteger bufferedCount = new AtomicInteger(0);
    private final AtomicInteger currentBatchBytes = new AtomicInteger(0);

    private static final java.util.concurrent.ScheduledExecutorService scheduler = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(
            new com.google.common.util.concurrent.ThreadFactoryBuilder().setNameFormat("pulse-interval-flusher").setDaemon(true).build()
    );
    private java.util.concurrent.ScheduledFuture<?> intervalTask;

    private static final int BYPASS = 1;
    private static final int INSTANT = 2;
    // The table is immutable after publication so each send sees one config generation.
    private static volatile @Nullable Reference2IntOpenHashMap<Class<?>> packetClasses;

    private final VirtualBlockTracker virtualView = new VirtualBlockTracker();
    private boolean manualFakeMode = false;


    public PulseBuffer(ServerCommonPacketListenerImpl listener) {
        this.listener = listener;
        if (packetClasses == null) {
            reload();
        }
        setupIntervalTask();
    }

    private void setupIntervalTask() {
        if (ConfigManager.batchingMode == ConfigManager.BatchingMode.INTERVAL) {
            intervalTask = scheduler.scheduleAtFixedRate(() -> flush(FlushReason.INTERVAL),
                    ConfigManager.flushInterval, ConfigManager.flushInterval, java.util.concurrent.TimeUnit.MILLISECONDS);
        }
    }

    public void stop() {
        if (intervalTask != null) {
            intervalTask.cancel(false);
        }
    }

    public static synchronized void reload() {
        var classes = new Reference2IntOpenHashMap<Class<?>>();
        resolveClasses(ConfigManager.instantPackets, classes, INSTANT);
        resolveClasses(ConfigManager.ignoredPackets, classes, BYPASS);

        addFlags(classes, net.minecraft.network.protocol.game.ClientboundPlayerChatPacket.class, BYPASS);
        addFlags(classes, net.minecraft.network.protocol.game.ClientboundSystemChatPacket.class, BYPASS);
        addFlags(classes, net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket.class, BYPASS);
        addFlags(classes, net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket.class, BYPASS);
        addFlags(classes, net.minecraft.network.protocol.common.ClientboundKeepAlivePacket.class, INSTANT);
        addFlags(classes, net.minecraft.network.protocol.common.ClientboundDisconnectPacket.class, INSTANT);
        addFlags(classes, net.minecraft.network.protocol.login.ClientboundLoginDisconnectPacket.class, INSTANT);
        addFlags(classes, net.minecraft.network.protocol.status.ClientboundStatusResponsePacket.class, INSTANT);
        addFlags(classes, net.minecraft.network.protocol.common.ClientboundPingPacket.class, INSTANT);

        packetClasses = classes;
    }

    private static void addFlags(Reference2IntOpenHashMap<Class<?>> classes, Class<?> type, int flags) {
        classes.put(type, classes.getInt(type) | flags);
    }

    private static void resolveClasses(List<String> names, Reference2IntOpenHashMap<Class<?>> into, int flags) {
        for (String name : names) {
            try {
                String[] packages = {
                        "net.minecraft.network.protocol.game.",
                        "net.minecraft.network.protocol.common.",
                        "net.minecraft.network.protocol.login.",
                        "net.minecraft.network.protocol.status.",
                        "net.minecraft.network.protocol.handshake."
                };
                boolean found = false;
                for (String pkg : packages) {
                    try {
                        addFlags(into, Class.forName(pkg + name), flags);
                        found = true;
                        break;
                    } catch (ClassNotFoundException ignored) {}
                }
                if (!found) {
                    addFlags(into, Class.forName(name), flags);
                }
            } catch (Exception ignored) {}
        }
    }

    private record PacketEntry(Packet<?> packet, @Nullable ChannelFutureListener listener) {}
    private final java.util.concurrent.ConcurrentLinkedQueue<PacketEntry> blockQueue = new java.util.concurrent.ConcurrentLinkedQueue<>();

    public void add(Packet<?> packet, @Nullable ChannelFutureListener sendListener){
        if (packet == null) return;

        if (packet instanceof ClientboundBlockUpdatePacket p) {
            BlockState fakeState = virtualView.getBlock(p.getPos());
            if (fakeState != null) {
                packet = new ClientboundBlockUpdatePacket(p.getPos(), fakeState);
            }
        } else if (packet instanceof ClientboundSectionBlocksUpdatePacket p) {
            flush(FlushReason.INSTANT);
            listener.connection.send(packet, sendListener, true);
            restoreVirtualBlocks(p.sectionPos.x(), p.sectionPos.z());
            return;
        }

        if (!ConfigManager.enabled) {
            listener.connection.send(packet, sendListener, true);
            return;
        }

        if (packet instanceof ClientboundLevelChunkWithLightPacket p) {
            flush(FlushReason.INSTANT);
            listener.connection.send(packet, sendListener, true);
            restoreVirtualBlocks(p.getX(), p.getZ());
            return;
        }

        var classes = java.util.Objects.requireNonNull(packetClasses);
        int flags = classes.getInt(packet.getClass());
        if ((flags & BYPASS) != 0 || !dev.pulsemc.pulse.ParallelWorlds.ownsConnection(listener)) { // Pulse - Parallel world ticking: only the player's own world thread buffers
            listener.connection.send(packet, sendListener, true);
            return;
        }

        // Join Safety
        if (!(listener instanceof ServerGamePacketListenerImpl)) {
            listener.connection.send(packet, sendListener, true);
            return;
        }

        Metrics.logicalCounter.incrementAndGet();

        // compatibility.emulate-events
        if (ConfigManager.emulateEvents) {
            if (PulsePacketSendEvent.getHandlerList().getRegisteredListeners().length > 0) {
                org.bukkit.entity.Player bukkitPlayer = ((ServerGamePacketListenerImpl) listener).getCraftPlayer();
                if (bukkitPlayer != null) {
                    PulsePacketSendEvent event = new PulsePacketSendEvent(bukkitPlayer, packet);
                    Bukkit.getPluginManager().callEvent(event);
                    if (event.isCancelled()) return;
                    packet = (Packet<?>) event.getPacket();
                    flags = classes.getInt(packet.getClass());
                }
            }
        }

        if (ConfigManager.optExplosions && isBlockUpdate(packet)) {
            handleBlockUpdate(packet, sendListener);
            return;
        }

        // Instant Packets
        if ((flags & INSTANT) != 0) {
            flush(FlushReason.INSTANT);
            listener.connection.send(packet, sendListener, true);
            Metrics.physicalCounter.incrementAndGet();
            return;
        }

        queuePacketToNetty(packet, sendListener);
    }

    /** Whether a flush would have something to send. */
    public boolean hasWork() {
        return bufferedCount.get() != 0 || !blockQueue.isEmpty() || listener.connection.pulse$hasOutbox();
    }

    /**
     * Sends all packets accumulated in the buffer to the client.
     */
    public synchronized void flush(FlushReason reason) {
        if (!blockQueue.isEmpty()) {
            processBlockQueue();
        }

        // Nothing queued by us. What others left in the channel is flushed at the end of the tick (resumeFlushing).
        if (bufferedCount.get() == 0 && !listener.connection.pulse$hasOutbox()) return; // Pulse - Main thread network outbox

        long pending = getPendingBytes();
        Metrics.totalBytesSent.addAndGet(pending);

        listener.connection.flushChannel();

        bufferedCount.set(0);
        currentBatchBytes.set(0);
        Metrics.physicalCounter.incrementAndGet();
    }

    /**
     * @return The bytes that are stored in the buffer.
     */
    public long getPendingBytes() {
        var channel = listener.connection.channel;
        if (channel != null && channel.unsafe() != null && channel.unsafe().outboundBuffer() != null) {
            return channel.unsafe().outboundBuffer().totalPendingWriteBytes();
        }
        return 0;
    }

    private void handleBlockUpdate(Packet<?> packet, @Nullable ChannelFutureListener listener) {
        if (isFakeBlock(packet) || manualFakeMode) {
            long key = getChunkKey(packet);

            if (packet instanceof net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket p) {
                virtualView.registerBlock(p.getPos(), p.getBlockState());
            }

            queuePacketToNetty(packet, listener);
            return;
        }
        blockQueue.add(new PacketEntry(packet, listener));
    }

    private void processBlockQueue() {
        if (blockQueue.isEmpty()) return;

        List<PacketEntry> processingQueue = new ArrayList<>();
        PacketEntry packetEntry;
        while ((packetEntry = blockQueue.poll()) != null) {
            processingQueue.add(packetEntry);
        }

        if (processingQueue.isEmpty()) return;

        if (!(listener instanceof ServerGamePacketListenerImpl gameListener) || gameListener.player == null) {
            processingQueue.forEach(e -> queuePacketToNetty(e.packet(), e.listener()));
            return;
        }

        Map<Long, List<PacketEntry>> batchMap = new HashMap<>();
        Map<Long, Integer> chunkBlockCounts = new HashMap<>();

        for (PacketEntry entry : processingQueue) {
            long key = getChunkKey(entry.packet());
            batchMap.computeIfAbsent(key, k -> new ArrayList<>()).add(entry);

            int count = 1;
            if (entry.packet() instanceof ClientboundSectionBlocksUpdatePacket sectionPacket) {
                count = sectionPacket.positions.length;
            }
            chunkBlockCounts.merge(key, count, Integer::sum);
        }

        for (Map.Entry<Long, List<PacketEntry>> entry : batchMap.entrySet()) {
            long chunkKey = entry.getKey();
            List<PacketEntry> entries = entry.getValue();
            int totalChanges = chunkBlockCounts.getOrDefault(chunkKey, 0);

            if (totalChanges >= ConfigManager.optExplosionThreshold) {
                if (virtualView.isChunkProtected(chunkKey)) {
                    entries.forEach(e -> queuePacketToNetty(e.packet(), e.listener()));
                    continue;
                }

                int x = ChunkPos.getX(chunkKey);
                int z = ChunkPos.getZ(chunkKey);
                LevelChunk chunk = gameListener.player.level().getChunkIfLoaded(x, z);

                if (chunk != null) {

                    // API Event
                    boolean shouldOptimize = true;
                    if (PulseChunkOptimizationEvent.getHandlerList().getRegisteredListeners().length > 0) {
                        PulseChunkOptimizationEvent event = new PulseChunkOptimizationEvent(
                                gameListener.getCraftPlayer(),
                                gameListener.getCraftPlayer().getWorld().getChunkAt(x, z),
                                totalChanges
                        );
                        Bukkit.getPluginManager().callEvent(event);
                        if (event.isCancelled()) shouldOptimize = false;
                    }

                    if (shouldOptimize) {
                        Metrics.optimizedChunks.incrementAndGet();
                        ClientboundLevelChunkWithLightPacket chunkPacket = new ClientboundLevelChunkWithLightPacket(chunk, gameListener.player.level().getLightEngine(), null, null);
                        queuePacketToNetty(chunkPacket, null);
                    } else {
                        entries.forEach(e -> queuePacketToNetty(e.packet(), e.listener()));
                    }
                } else {
                    entries.forEach(e -> queuePacketToNetty(e.packet(), e.listener()));
                }
            } else {
                entries.forEach(e -> queuePacketToNetty(e.packet(), e.listener()));
            }
        }
    }

    private boolean isBlockUpdate(Packet<?> packet) {
        return packet instanceof ClientboundBlockUpdatePacket ||
                packet instanceof ClientboundSectionBlocksUpdatePacket ||
                packet instanceof ClientboundBlockEntityDataPacket;
    }

    // Pulse start - Fast entity broadcast
    // Entity update packets broadcast by the tracker: plain game packets with no dispatch hooks, extra packets, flush
    // or batching special cases. Whether a broadcast qualifies is decided once (canFastBroadcast); each viewer then
    // only needs the connection state checks in Connection#pulse$fastSend.
    private static final ClassValue<Boolean> FAST_BROADCAST = new ClassValue<>() {
        @Override
        protected Boolean computeValue(final Class<?> type) {
            return type == net.minecraft.network.protocol.game.ClientboundMoveEntityPacket.Pos.class
                || type == net.minecraft.network.protocol.game.ClientboundMoveEntityPacket.PosRot.class
                || type == net.minecraft.network.protocol.game.ClientboundMoveEntityPacket.Rot.class
                || type == net.minecraft.network.protocol.game.ClientboundRotateHeadPacket.class
                || type == net.minecraft.network.protocol.game.ClientboundAnimatePacket.class
                || type == net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket.class
                || type == net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket.class
                || type == net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket.class
                || type == net.minecraft.network.protocol.game.ClientboundDamageEventPacket.class
                || type == net.minecraft.network.protocol.game.ClientboundHurtAnimationPacket.class
                || type == net.minecraft.network.protocol.game.ClientboundEntityEventPacket.class
                || type == net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket.class;
        }
    };

    public static boolean canFastBroadcast(final Packet<?> packet) {
        return ConfigManager.fastBroadcast && FAST_BROADCAST.get(packet.getClass()) && canQueueBroadcast(packet);
    }

    public static boolean canFastSoundBroadcast(final Packet<?> packet) {
        return ConfigManager.fastLocalSoundBroadcast
            && packet != null
            && (packet.getClass() == net.minecraft.network.protocol.game.ClientboundSoundPacket.class
                || packet.getClass() == net.minecraft.network.protocol.game.ClientboundSoundEntityPacket.class)
            && canQueueBroadcast(packet);
    }

    private static boolean canQueueBroadcast(final Packet<?> packet) {
        if (!ConfigManager.enabled || !ConfigManager.networkOutbox
            || !ca.spottedleaf.moonrise.common.util.TickThread.isTickThread()) {
            return false;
        }
        if (ConfigManager.emulateEvents && PulsePacketSendEvent.getHandlerList().getRegisteredListeners().length > 0) {
            return false;
        }
        final var classes = packetClasses;
        return classes != null && (classes.getInt(packet.getClass()) & (BYPASS | INSTANT)) == 0;
    }

    // One viewer's part of a shared broadcast batch. Returns false if it was not queued.
    public boolean pulse$queueShared(final SharedFrames.View view) {
        if (!dev.pulsemc.pulse.ParallelWorlds.ownsConnection(listener) || !listener.connection.pulse$fastSend(view)) {
            return false;
        }
        bufferedCount.incrementAndGet();
        return true;
    }

    // Returns false if the packet was not queued; the caller then uses the normal send path.
    public boolean pulse$fastQueue(final Packet<?> packet, final boolean aggregateMetrics) {
        if (!dev.pulsemc.pulse.ParallelWorlds.ownsConnection(listener) || !listener.connection.pulse$fastSend(packet)) { // Pulse - Parallel world ticking
            return false;
        }
        if (!aggregateMetrics) {
            Metrics.logicalCounter.incrementAndGet();
        }
        final int count = bufferedCount.incrementAndGet();
        if ((count & 31) == 0 && getPendingBytes() > (ConfigManager.maxBatchBytes - ConfigManager.safetyMargin)) {
            flush(FlushReason.LIMIT_BYTES);
        } else if (count >= ConfigManager.maxBatchSize) {
            flush(FlushReason.LIMIT_COUNT);
        }
        return true;
    }
    // Pulse end - Fast entity broadcast

    public void queuePacketToNetty(Packet<?> packet, @Nullable ChannelFutureListener listenerCb) {
        listener.connection.send(packet, listenerCb, false);
        int count = bufferedCount.incrementAndGet();

        // Reading the channel's pending byte count touches state the IO thread keeps updating; sample it every
        // 32 packets instead of on every packet.
        if ((count & 31) == 0 && getPendingBytes() > (ConfigManager.maxBatchBytes - ConfigManager.safetyMargin)) {
            flush(FlushReason.LIMIT_BYTES);
            return;
        }

        if (count >= ConfigManager.maxBatchSize) {
            flush(FlushReason.LIMIT_COUNT);
        }
    }

    private long getChunkKey(Packet<?> packet) {
        if (packet instanceof ClientboundBlockUpdatePacket blockPacket) {
            return ChunkPos.asLong(blockPacket.getPos());
        } else if (packet instanceof ClientboundSectionBlocksUpdatePacket sectionPacket) {
            return sectionPacket.sectionPos.chunk().toLong();
        } else if (packet instanceof ClientboundBlockEntityDataPacket dataPacket) {
            return ChunkPos.asLong(dataPacket.getPos());
        }
        return 0;
    }

    private void restoreVirtualBlocks(int chunkX, int chunkZ) {
        Map<BlockPos, BlockState> blocks = virtualView.getBlocksInChunk(chunkX, chunkZ);
        if (blocks == null) return;

        blocks.forEach((pos, state) -> {
            net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket repair =
                    new net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket(pos, state);
            listener.connection.send(repair, null, true);
        });
    }

    public VirtualBlockTracker getVirtualBlockTracker() {
        return virtualView;
    }

    private boolean isFakeBlock(Packet<?> packet) {
        if (!(this.listener instanceof ServerGamePacketListenerImpl gameListener)) return false;
        try {
            if (packet instanceof net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket p) {
                return !p.getBlockState().equals(gameListener.player.level().getBlockState(p.getPos()));
            }
            if (packet instanceof net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket p) {
                if (p.positions.length > 0) {
                    var pos = p.sectionPos.relativeToBlockPos(p.positions[0]);
                    return !p.states[0].equals(gameListener.player.level().getBlockState(pos));
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    public void setManualFakeMode(boolean state) {
        this.manualFakeMode = state;
    }

    @Override
    public void flush() {
        this.flush(FlushReason.MANUAL);
    }
}

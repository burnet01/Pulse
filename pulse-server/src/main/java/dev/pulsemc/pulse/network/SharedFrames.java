package dev.pulsemc.pulse.network;

import dev.pulsemc.pulse.ConfigManager;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Arrays;
import java.util.List;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.GameProtocols;
import net.minecraft.network.syncher.EntityDataSerializer;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

/**
 * Shared broadcast frames: one world's entity broadcasts for the current tick.
 * <p>
 * In a crowd every player's movement goes to every other player. Sending those packets one by one costs a queue
 * insert on the tick thread and a full encode, frame and buffer on the network thread per packet per viewer: a
 * million of each per tick with 1000 players in one place. Here a packet is encoded once, together with a bit mask of
 * the players that get it. When the tracker finishes, each viewer gets a single outbox entry, and the network thread
 * copies that viewer's byte ranges (usually a few long runs) into one buffer.
 * <p>
 * The bytes are exactly what the normal pipeline would produce below the compression threshold. Packets that can't be
 * shared (above the threshold, or with text or items that are encoded per player), and connections with handlers
 * added by plugins, get the normal packets in the same order instead.
 * <p>
 * Recording happens only on the thread that ticks the world. A queued batch is immutable.
 */
public final class SharedFrames {

    private static final int MAX_FRAMES = 1 << 16;

    private static volatile @Nullable ProtocolInfo<ClientGamePacketListener> protocol;
    private static volatile @Nullable Object protocolRegistries;

    private @Nullable Batch current;

    /** Whether the current thread may record for this world. */
    public static boolean canRecord(final ServerLevel level) {
        return ConfigManager.sharedFrames && (dev.pulsemc.pulse.ParallelWorlds.inParallelPhase()
            ? level.pulse$tickThread == Thread.currentThread()
            : MinecraftServer.getServer().isSameThread());
    }

    /** Records a packet for every player slot set in the first {@code words} longs of {@code mask} (copied). */
    public int add(final ServerLevel level, final Packet<?> packet, final long[] mask, final int words) {
        int viewers = 0;
        int used = 0;
        for (int i = 0; i < words; ++i) {
            if (mask[i] != 0L) {
                viewers += Long.bitCount(mask[i]);
                used = i + 1;
            }
        }
        if (viewers == 0) {
            return 0;
        }
        if (this.current != null && this.current.frames >= MAX_FRAMES) {
            this.seal(level);
        }
        if (this.current == null) {
            this.current = new Batch(Math.max(used, (ChunkMap.PULSE_SLOT_OWNERS.length + 63) >>> 6), level.getServer().getCompressionThreshold(), this.lastFrames, this.lastBytes);
        }
        this.current.add(level, packet, mask, used);
        return viewers;
    }

    private int lastFrames = 64;
    private int lastBytes = 1024;

    /** Queues everything recorded so far to its viewers. */
    public void seal(final ServerLevel level) {
        final Batch batch = this.current;
        if (batch == null) {
            return;
        }
        this.current = null;
        this.lastFrames = batch.frames;
        this.lastBytes = batch.data.writerIndex();
        final ServerPlayer[] owners = ChunkMap.PULSE_SLOT_OWNERS;
        for (int word = 0; word < batch.words; ++word) {
            for (long bits = batch.viewers[word]; bits != 0L; bits &= bits - 1) {
                final int slot = (word << 6) + Long.numberOfTrailingZeros(bits);
                final ServerPlayer viewer = slot < owners.length ? owners[slot] : null;
                // A viewer that quit, or changed worlds since, has dropped these entities on the client as well.
                if (viewer == null || viewer.connection == null || viewer.connection.player != viewer || viewer.level() != level) {
                    continue;
                }
                viewer.connection.pulse$sendShared(new View(batch, slot));
            }
        }
    }

    /** One viewer's part of a sealed batch. */
    public record View(Batch batch, int slot) {
        /** The batch, ready to be read: whoever gets here first (normally a network thread) prepares it. */
        @Override
        public Batch batch() {
            this.batch.prepare();
            return this.batch;
        }
    }

    public static final class Batch {
        private int words;
        private final int threshold;
        private final ByteBuf data;
        int frames;
        private int[] ends;
        private Packet<?>[] packets;
        private long[] plain; // bit per frame that has to be sent as a normal packet
        private boolean hasPlain;
        private long[] masks; // frame * words + (slot >> 6)
        private long[] viewers; // every slot set in any mask
        // After sealing:
        private volatile boolean sealed;
        private long[] columns; // slot * frameWords + (frame >> 6)
        private int frameWords;
        private byte[] bytes;

        Batch(final int words, final int threshold, final int expectedFrames, final int expectedBytes) {
            this.words = words;
            this.threshold = threshold;
            final int capacity = Math.max(64, expectedFrames + (expectedFrames >> 3));
            this.data = Unpooled.buffer(Math.max(1024, expectedBytes + (expectedBytes >> 3)));
            this.ends = new int[capacity];
            this.packets = new Packet<?>[capacity];
            this.plain = new long[(capacity + 63) >>> 6];
            this.masks = new long[capacity * words];
            this.viewers = new long[words];
        }

        void add(final ServerLevel level, final Packet<?> packet, final long[] mask, final int used) {
            if (used > this.words) {
                final long[] wider = new long[this.packets.length * used];
                for (int i = 0; i < this.frames; ++i) {
                    System.arraycopy(this.masks, i * this.words, wider, i * used, this.words);
                }
                this.masks = wider;
                this.viewers = Arrays.copyOf(this.viewers, used);
                this.words = used;
            }
            final int frame = this.frames;
            if (frame == this.packets.length) {
                final int capacity = frame * 2;
                this.ends = Arrays.copyOf(this.ends, capacity);
                this.packets = Arrays.copyOf(this.packets, capacity);
                this.plain = Arrays.copyOf(this.plain, (capacity + 63) >>> 6);
                this.masks = Arrays.copyOf(this.masks, capacity * this.words);
            }
            for (int i = 0; i < used; ++i) {
                this.viewers[i] |= mask[i];
            }
            if (!this.encode(level, packet)) {
                this.plain[frame >>> 6] |= 1L << frame;
                this.hasPlain = true;
            }
            this.ends[frame] = this.data.writerIndex();
            this.packets[frame] = packet;
            System.arraycopy(mask, 0, this.masks, frame * this.words, used);
            this.frames = frame + 1;
        }

        // Appends [frame length][0 = not compressed][packet], like prepender + compress + encoder do.
        private boolean encode(final ServerLevel level, final Packet<?> packet) {
            if (!shareable(packet)) {
                return false;
            }
            final ByteBuf out = this.data;
            final int start = out.writerIndex();
            final boolean compression = this.threshold >= 0;
            final int header = compression ? 2 : 1;
            try {
                out.writeZero(header);
                protocolFor(level).codec().encode(out, (Packet<ClientGamePacketListener>) packet);
            } catch (final Throwable throwable) {
                out.writerIndex(start); // the normal path reports the error
                return false;
            }
            final int size = out.writerIndex() - start - header;
            if (compression && size >= this.threshold) {
                out.writerIndex(start);
                return false;
            }
            final int length = size + header - 1;
            if (length < 128) {
                out.setByte(start, length);
                return true;
            }
            if (length >= 1 << 14) {
                out.writerIndex(start);
                return false;
            }
            out.writeByte(0); // two byte length: move the body up by one
            final byte[] array = out.array();
            System.arraycopy(array, out.arrayOffset() + start + 1, array, out.arrayOffset() + start + 2, length);
            out.setByte(start, (length & 127) | 128);
            out.setByte(start + 1, length >>> 7);
            return true;
        }

        /**
         * Turns the viewers per frame into frames per viewer. Done by the first thread that reads the batch, normally a
         * network thread and not the tick thread. Nothing is recorded anymore once a batch was queued.
         */
        private void prepare() {
            if (!this.sealed) {
                synchronized (this) {
                    if (!this.sealed) {
                        this.seal();
                        this.sealed = true;
                    }
                }
            }
        }

        private void seal() {
            final int words = this.words;
            final int frameWords = (this.frames + 63) >>> 6;
            this.frameWords = frameWords;
            this.bytes = this.data.array();
            this.columns = new long[(words << 6) * frameWords];
            final long[] square = new long[64];
            for (int block = 0; block < frameWords; ++block) {
                final int first = block << 6;
                final int count = Math.min(64, this.frames - first);
                for (int word = 0; word < words; ++word) {
                    long any = 0L;
                    for (int i = 0; i < count; ++i) {
                        any |= square[i] = this.masks[(first + i) * words + word];
                    }
                    if (any == 0L) {
                        continue;
                    }
                    Arrays.fill(square, count, 64, 0L);
                    transpose(square);
                    for (int i = 0; i < 64; ++i) {
                        this.columns[((word << 6) + i) * frameWords + block] = square[i];
                    }
                }
            }
            this.masks = null;
        }

        /** Index of the next frame at or after {@code from} that the viewer gets, or the frame count. */
        public int next(final int slot, final int from) {
            return this.scan(slot * this.frameWords, from, 0L);
        }

        /** End (exclusive) of the run of frames starting at {@code from} that can be copied in one piece. */
        public int runEnd(final int slot, final int from) {
            int end = this.scan(slot * this.frameWords, from, -1L);
            if (this.hasPlain) {
                for (int i = from; i < end; ++i) {
                    if (this.isPlain(i)) {
                        end = i;
                        break;
                    }
                }
            }
            return end;
        }

        private int scan(final int column, final int from, final long invert) {
            if (from >= this.frames) {
                return this.frames;
            }
            int word = from >>> 6;
            long bits = (this.columns[column + word] ^ invert) & (-1L << from);
            while (bits == 0L) {
                if (++word == this.frameWords) {
                    return this.frames;
                }
                bits = this.columns[column + word] ^ invert;
            }
            return Math.min(this.frames, (word << 6) + Long.numberOfTrailingZeros(bits));
        }

        public boolean isPlain(final int frame) {
            return this.hasPlain && (this.plain[frame >>> 6] & (1L << frame)) != 0L;
        }

        public int frames() {
            return this.frames;
        }

        public Packet<?> packet(final int frame) {
            return this.packets[frame];
        }

        public boolean compressed() {
            return this.threshold >= 0;
        }

        public int start(final int frame) {
            return frame == 0 ? 0 : this.ends[frame - 1];
        }

        public byte[] bytes() {
            return this.bytes;
        }
    }

    // 64x64 bit matrix transpose: bit j of row i becomes bit i of row j.
    private static void transpose(final long[] a) {
        long m = 0x00000000FFFFFFFFL;
        for (int j = 32; j != 0; j >>= 1, m ^= m << j) {
            for (int k = 0; k < 64; k = ((k | j) + 1) & ~j) {
                final long t = ((a[k] >>> j) ^ a[k | j]) & m;
                a[k | j] ^= t;
                a[k] ^= t << j;
            }
        }
    }

    private static ProtocolInfo<ClientGamePacketListener> protocolFor(final ServerLevel level) {
        final Object registries = level.getServer().registryAccess();
        ProtocolInfo<ClientGamePacketListener> info = protocol;
        if (info == null || protocolRegistries != registries) {
            synchronized (SharedFrames.class) {
                info = GameProtocols.CLIENTBOUND_TEMPLATE.bind(RegistryFriendlyByteBuf.decorator(level.getServer().registryAccess()));
                protocol = info;
                protocolRegistries = registries;
            }
        }
        return info;
    }

    // Text is translated to each player's locale and items may be obfuscated while encoding; only plain values are shared.
    private static boolean shareable(final Packet<?> packet) {
        if (packet instanceof ClientboundSetEntityDataPacket data) {
            final List<SynchedEntityData.DataValue<?>> values = data.packedItems();
            for (int i = 0, len = values.size(); i < len; ++i) {
                final EntityDataSerializer<?> type = values.get(i).serializer();
                if (type != EntityDataSerializers.BYTE && type != EntityDataSerializers.INT && type != EntityDataSerializers.LONG
                    && type != EntityDataSerializers.FLOAT && type != EntityDataSerializers.BOOLEAN && type != EntityDataSerializers.POSE) {
                    return false;
                }
            }
        }
        return true;
    }
}

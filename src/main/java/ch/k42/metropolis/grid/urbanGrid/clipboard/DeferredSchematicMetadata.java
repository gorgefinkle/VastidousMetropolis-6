package ch.k42.metropolis.grid.urbanGrid.clipboard;

import ch.k42.metropolis.generator.MetropolisGenerator;
import ch.k42.metropolis.grid.urbanGrid.provider.ChunkPopulationFlags;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.zip.CRC32;

/**
 * Restored R30ea deferred tile-entity metadata spool. This is the legacy baseline,
 * NOT the upcoming lossless bounded-work-queue redesign. All records are retained
 * on disk until their original completion path acknowledges them.
 */
public final class DeferredSchematicMetadata {
    private static final int MAGIC = 1297367602;
    private static final int MAX_FILE=2_000_000;
    private static final int WINDOW=96;
    private static final int SCANS_PER_TICK=48;
    private static final int COMPLETES_PER_TICK=8;
    private static final long BUDGET_NS=6_000_000L;
    private static final int SHARDS=256;
    private static final Map<UUID,Scope> scopes=new HashMap<>();
    private DeferredSchematicMetadata(){}

    public record Placement(String source,int baseX,int baseZ,int streetLevel,int blockY,
                            int[] tile,int[] head,int[] chest,int[] spawner,long[] halo){}
    static long key(int x,int z){return ((long)x<<32)^((long)z&0xffffffffL);}
    public static Set<Long> requiredChunks(List<int[]> coords){
        Set<Long> result=new HashSet<>();
        for(int[] cell:coords){
            if(cell==null||cell.length<2)continue;
            long minX=Math.floorDiv((long)cell[0]-2,16),maxX=Math.floorDiv((long)cell[0]+2,16);
            long minZ=Math.floorDiv((long)cell[1]-2,16),maxZ=Math.floorDiv((long)cell[1]+2,16);
            for(long x=minX;x<=maxX;x++)for(long z=minZ;z<=maxZ;z++){
                if(x>=Integer.MIN_VALUE&&x<=Integer.MAX_VALUE&&z>=Integer.MIN_VALUE&&z<=Integer.MAX_VALUE)
                    result.add(key((int)x,(int)z));
            }
        }
        return result;
    }
    public static void enqueue(MetropolisGenerator generator,Placement placement){
        World world=generator.getWorld();Plugin plugin=generator.getPlugin();
        if(world==null||plugin==null||!plugin.isEnabled())
            throw new IllegalStateException("Cannot persist schematic metadata outside active world");
        Scope scope=scopes.computeIfAbsent(world.getUID(),u->new Scope(world,plugin));
        scope.generator=generator;
        try{scope.store(placement);}
        catch(IOException e){throw new IllegalStateException("Cannot durably spool tile metadata: "+placement.source(),e);}
        scope.ensureScanner();
    }
    public static void resume(Plugin plugin){
        for(World world:Bukkit.getWorlds()){
            if(Files.isDirectory(root(plugin,world))){
                Scope scope=scopes.computeIfAbsent(world.getUID(),u->new Scope(world,plugin));
                scope.findGenerator();scope.ensureScanner();
            }
        }
    }
    public static void shutdownNow(){
        for(Scope scope:new ArrayList<>(scopes.values()))scope.shutdown();
        scopes.clear();
    }
    private static Path root(Plugin plugin,World world){return plugin.getDataFolder().toPath().resolve("pending-tile-nbt").resolve(world.getUID().toString());}
    private static byte[] encode(Placement p)throws IOException{
        ByteArrayOutputStream raw=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(raw)){
            out.writeInt(MAGIC);out.writeUTF(p.source());
            out.writeInt(p.baseX());out.writeInt(p.baseZ());out.writeInt(p.streetLevel());out.writeInt(p.blockY());
            writeArray(out,p.tile());writeArray(out,p.head());writeArray(out,p.chest());writeArray(out,p.spawner());
            out.writeInt(p.halo().length);for(long id:p.halo())out.writeLong(id);
        }
        byte[] bytes=raw.toByteArray();CRC32 crc=new CRC32();crc.update(bytes);
        ByteArrayOutputStream framed=new ByteArrayOutputStream(bytes.length+12);
        try(DataOutputStream out=new DataOutputStream(framed)){
            out.writeInt(bytes.length);out.write(bytes);out.writeLong(crc.getValue());
        }
        if(framed.size()>MAX_FILE)throw new IOException("Metadata job exceeds max file size");
        return framed.toByteArray();
    }
    private static void writeArray(DataOutputStream out,int[] coords)throws IOException{
        if(coords.length%3!=0)throw new IOException("Metadata coordinate array not triples");
        out.writeInt(coords.length/3);for(int c:coords)out.writeInt(c);
    }
    private static int[] readArray(DataInputStream in)throws IOException{
        int count=in.readInt();
        if(count<0||count>100_000)throw new IOException("Invalid job element count: "+count);
        int[] result=new int[count*3];for(int i=0;i<result.length;i++)result[i]=in.readInt();return result;
    }
    private static Placement decode(byte[] data)throws IOException{
        try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(data))){
            int len=in.readInt();
            if(len<12||len>MAX_FILE-12||len!=data.length-12)throw new IOException("Invalid metadata job length");
            byte[] bytes=new byte[len];in.readFully(bytes);long expected=in.readLong();
            CRC32 crc=new CRC32();crc.update(bytes);
            if(crc.getValue()!=expected)throw new IOException("Corrupt metadata job checksum");
            try(DataInputStream payload=new DataInputStream(new ByteArrayInputStream(bytes))){
                if(payload.readInt()!=MAGIC)throw new IOException("Unsupported metadata spool version");
                String source=payload.readUTF();
                int baseX=payload.readInt(),baseZ=payload.readInt(),street=payload.readInt(),y=payload.readInt();
                int[] tile=readArray(payload),head=readArray(payload),chest=readArray(payload),spawner=readArray(payload);
                int n=payload.readInt();
                if(n<1||n>512)throw new IOException("Invalid chunk halo size "+n);
                long[] halo=new long[n];for(int i=0;i<n;i++)halo[i]=payload.readLong();
                if(payload.available()!=0)throw new IOException("Trailing metadata bytes");
                return new Placement(source,baseX,baseZ,street,y,tile,head,chest,spawner,halo);
            }
        }
    }
    private static String fingerprint(Placement p){
        try{
            MessageDigest hash=MessageDigest.getInstance("SHA-256");
            String subject=p.source()+"|"+p.baseX()+"|"+p.baseZ()+"|"+p.streetLevel()+"|"+p.blockY()
                    +"|"+Arrays.hashCode(p.tile())+"|"+Arrays.hashCode(p.head())
                    +"|"+Arrays.hashCode(p.chest())+"|"+Arrays.hashCode(p.spawner());
            byte[] digest=hash.digest(subject.getBytes(StandardCharsets.UTF_8));
            StringBuilder str=new StringBuilder(32);
            for(int i=0;i<16;i++)str.append(String.format(Locale.ROOT,"%02x",digest[i]&255));
            return str.toString();
        }catch(NoSuchAlgorithmException e){throw new AssertionError(e);}
    }

    private static final class Slot implements ch.k42.metropolis.generator.PlacementWorkQueue.Work {
        final Scope scope;
        final Path path;
        final Set<Long> tickets = new HashSet<>();
        int failures;
        int missingSourceChecks;
        ch.k42.metropolis.generator.PlacementWorkQueue.Handle handle;

        Slot(Scope scope, Path path) {
            this.scope = scope;
            this.path = path;
        }

        @Override
        public ch.k42.metropolis.generator.PlacementWorkQueue.Result drain() {
            if (!scope.plugin.isEnabled()) {
                return ch.k42.metropolis.generator.PlacementWorkQueue.Result.retryAfter(100L);
            }
            if (!Files.isRegularFile(path)) {
                scope.plugin.getLogger().warning("Deferred metadata job disappeared before restore; durable path missing: " + path);
                return ch.k42.metropolis.generator.PlacementWorkQueue.Result.retryAfter(200L);
            }

            try {
                if (Files.size(path) > MAX_FILE) throw new IOException("Oversized metadata job file");
                Placement job = decode(Files.readAllBytes(path));
                FileClipboard source = FileClipboard.deferredSource(job.source());
                if (source == null) {
                    if (++missingSourceChecks == 1 || missingSourceChecks % 200 == 0) {
                        scope.plugin.getLogger().warning("Deferred metadata source unavailable; job remains WAITING: " + job.source());
                    }
                    return ch.k42.metropolis.generator.PlacementWorkQueue.Result.retryAfter(200L);
                }

                for (long id : job.halo()) {
                    int x = (int) (id >> 32);
                    int z = (int) id;
                    if (!scope.world.isChunkLoaded(x, z)) {
                        if (scope.requestLoad(this, id)) {
                            return ch.k42.metropolis.generator.PlacementWorkQueue.Result.waitingFor(Set.of(id));
                        }
                        return ch.k42.metropolis.generator.PlacementWorkQueue.Result.retryAfter(20L);
                    }
                    if (!ChunkPopulationFlags.isComplete(scope.world, x, z,
                            ChunkPopulationFlags.key(scope.plugin))) {
                        return ch.k42.metropolis.generator.PlacementWorkQueue.Result.waitingFor(Set.of(id));
                    }
                    scope.acquireTicket(this, id);
                }

                source.restoreDeferredMetadata(scope.generator, job);

                // Do not acknowledge the durable record until the complete
                // restore call has returned successfully.
                Files.delete(path);
                scope.releaseTickets(this);
                failures = 0;
                return ch.k42.metropolis.generator.PlacementWorkQueue.Result.complete();
            } catch (IOException failure) {
                scope.releaseTickets(this);
                if (++failures == 1 || failures % 200 == 0) {
                    scope.plugin.getLogger().severe("Deferred metadata restore remains queued: " + path + " " + failure);
                }
                return ch.k42.metropolis.generator.PlacementWorkQueue.Result.retryAfter(200L);
            } catch (RuntimeException failure) {
                scope.releaseTickets(this);
                if (++failures == 1 || failures % 40 == 0) {
                    scope.plugin.getLogger().warning("Deferred metadata restore retry: " + failure);
                }
                return ch.k42.metropolis.generator.PlacementWorkQueue.Result.retryAfter(100L);
            }
        }
    }

    private static final class Scope implements Runnable {
        private static final int MAX_CONCURRENT_CHUNK_LOADS = 8;
        private static final long CHUNK_LOAD_TIMEOUT_TICKS = 100L;
        private static final int SCANS_PER_TICK = 256;

        final World world;
        final Plugin plugin;
        final Path base;
        final Set<Path> registered = new HashSet<>();
        final Map<Path, Slot> slots = new HashMap<>();
        final Map<Long, CompletableFuture<Chunk>> chunkLoads = new HashMap<>();
        final Map<Long, BukkitTask> chunkLoadTimeouts = new HashMap<>();
        final Map<Long, Integer> ticketRefs = new HashMap<>();
        final Set<Long> ownedTickets = new HashSet<>();

        BukkitTask scanner;
        MetropolisGenerator generator;
        DirectoryStream<Path> listing;
        Iterator<Path> iterator;
        int nextShard;
        long ticks;
        long lastLog;
        long lastMissingSourceWarn;
        long createdSinceLog;
        long successesSinceLog;
        long loadFailuresSinceLog;
        long lastSweepTick;
        boolean fullSweepComplete;
        boolean closed;

        Scope(World world, Plugin plugin) {
            this.world = world;
            this.plugin = plugin;
            this.base = root(plugin, world);
            recoverTempRecords();
        }

        private void recoverTempRecords() {
            if (!Files.isDirectory(base)) return;
            for (int shard = 0; shard < SHARDS; shard++) {
                Path folder = base.resolve(String.format(Locale.ROOT, "%02x", shard));
                if (!Files.isDirectory(folder)) continue;
                try (DirectoryStream<Path> temps = Files.newDirectoryStream(folder, ".metadata-*.tmp")) {
                    for (Path temp : temps) {
                        try {
                            if (Files.size(temp) > MAX_FILE) continue;
                            Placement placement = decode(Files.readAllBytes(temp));
                            Path target = folder.resolve(fingerprint(placement) + ".job");
                            if (Files.exists(target)) Files.delete(temp);
                            else Files.move(temp, target);
                        } catch (IOException failure) {
                            plugin.getLogger().warning("Deferred metadata temporary recovery failed: " + temp + " " + failure);
                        }
                    }
                } catch (IOException failure) {
                    plugin.getLogger().warning("Deferred metadata recovery scan failed: " + failure);
                }
            }
        }

        synchronized void findGenerator() {
            if (generator == null) {
                ChunkGenerator candidate = world.getGenerator();
                if (candidate instanceof MetropolisGenerator metropolis) generator = metropolis;
            }
        }

        synchronized void ensureScanner() {
            if (closed || scanner != null || !plugin.isEnabled() || fullSweepComplete) return;
            scanner = Bukkit.getScheduler().runTaskTimer(plugin, this, 1L, 1L);
        }

        synchronized void register(Path path) {
            if (closed || !plugin.isEnabled() || !registered.add(path)) return;
            Slot slot = new Slot(this, path);
            slots.put(path, slot);
            slot.handle = ch.k42.metropolis.generator.PlacementWorkQueue.submit(
                    plugin, world, path, slot, true, () -> finished(slot));
            ensureScanner();
        }

        synchronized void finished(Slot slot) {
            releaseTickets(slot);
            registered.remove(slot.path);
            slots.remove(slot.path);
            successesSinceLog++;
        }

        void store(Placement placement) throws IOException {
            String id = fingerprint(placement);
            Path folder = base.resolve(id.substring(0, 2));
            Files.createDirectories(folder);
            Path target = folder.resolve(id + ".job");
            if (!Files.exists(target)) {
                byte[] data = encode(placement);
                Path temporary = Files.createTempFile(folder, ".metadata-", ".tmp");
                try {
                    Files.write(temporary, data, StandardOpenOption.TRUNCATE_EXISTING);
                    try {
                        Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
                    } catch (AtomicMoveNotSupportedException unsupported) {
                        Files.move(temporary, target);
                    } catch (FileAlreadyExistsException duplicate) {
                        // An identical durable record already owns this placement.
                    }
                } finally {
                    Files.deleteIfExists(temporary);
                }
                createdSinceLog++;
            }
            register(target);
        }

        private void closeListing() {
            if (listing != null) {
                try { listing.close(); } catch (IOException ignored) { }
            }
            listing = null;
            iterator = null;
        }

        private Path nextPath() {
            if (fullSweepComplete) return null;
            for (int attempts = 0; attempts < SHARDS + 1; attempts++) {
                if (iterator != null && iterator.hasNext()) return iterator.next();
                closeListing();
                int shard = nextShard;
                nextShard = (nextShard + 1) % SHARDS;
                if (nextShard == 0) {
                    fullSweepComplete = true;
                    lastSweepTick = ticks;
                }
                Path folder = base.resolve(String.format(Locale.ROOT, "%02x", shard));
                if (!Files.isDirectory(folder)) continue;
                try {
                    listing = Files.newDirectoryStream(folder, "*.job");
                    iterator = listing.iterator();
                } catch (IOException failure) {
                    plugin.getLogger().warning("Deferred metadata scan failed: " + failure);
                    closeListing();
                }
            }
            return null;
        }

        boolean requestLoad(Slot slot, long id) {
            if (!plugin.isEnabled() || slot.handle == null) return false;
            CompletableFuture<Chunk> existing = chunkLoads.get(id);
            if (existing != null) return true;
            if (chunkLoads.size() >= MAX_CONCURRENT_CHUNK_LOADS) return false;

            int x = (int) (id >> 32);
            int z = (int) id;
            CompletableFuture<Chunk> future;
            try {
                future = world.getChunkAtAsync(x, z, false);
            } catch (RuntimeException failure) {
                loadFailuresSinceLog++;
                return false;
            }
            chunkLoads.put(id, future);
            try {
                BukkitTask timeout = Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (!chunkLoads.remove(id, future)) return;
                    chunkLoadTimeouts.remove(id);
                    loadFailuresSinceLog++;
                    ch.k42.metropolis.generator.PlacementWorkQueue.retryDependency(
                            world, x, z, CHUNK_LOAD_TIMEOUT_TICKS);
                }, CHUNK_LOAD_TIMEOUT_TICKS);
                chunkLoadTimeouts.put(id, timeout);
            } catch (RuntimeException rejected) {
                chunkLoads.remove(id, future);
                loadFailuresSinceLog++;
                return false;
            }

            future.whenComplete((chunk, error) -> {
                try {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (!chunkLoads.remove(id, future)) return;
                        BukkitTask timeout = chunkLoadTimeouts.remove(id);
                        if (timeout != null) timeout.cancel();
                        if (closed || !plugin.isEnabled()) return;
                        if (error != null || chunk == null || !world.isChunkLoaded(x, z)) {
                            loadFailuresSinceLog++;
                            ch.k42.metropolis.generator.PlacementWorkQueue.retryDependency(
                                    world, x, z, CHUNK_LOAD_TIMEOUT_TICKS);
                        } else {
                            ch.k42.metropolis.generator.PlacementWorkQueue.dependencyCompleted(world, x, z);
                        }
                    });
                } catch (RuntimeException schedulingFailure) {
                    plugin.getLogger().warning(
                            "Could not publish deferred metadata chunk-load completion: " + schedulingFailure);
                }
            });
            return true;
        }

        void acquireTicket(Slot slot, long id) {
            if (!slot.tickets.add(id)) return;
            int refs = ticketRefs.getOrDefault(id, 0);
            if (refs == 0) {
                int x = (int) (id >> 32);
                int z = (int) id;
                if (world.addPluginChunkTicket(x, z, plugin)) {
                    ownedTickets.add(id);
                } else if (!world.isChunkLoaded(x, z)) {
                    slot.tickets.remove(id);
                    return;
                }
            }
            ticketRefs.put(id, refs + 1);
        }

        synchronized void releaseTickets(Slot slot) {
            for (long id : new HashSet<>(slot.tickets)) {
                slot.tickets.remove(id);
                int refs = ticketRefs.getOrDefault(id, 0);
                if (refs <= 1) {
                    ticketRefs.remove(id);
                    if (ownedTickets.remove(id)) {
                        try {
                            world.removePluginChunkTicket((int) (id >> 32), (int) id, plugin);
                        } catch (RuntimeException failure) {
                            plugin.getLogger().warning("Could not release deferred metadata chunk ticket: " + failure);
                        }
                    }
                } else {
                    ticketRefs.put(id, refs - 1);
                }
            }
        }

        synchronized void shutdown() {
            if (closed) return;
            closed = true;
            if (scanner != null) {
                try { scanner.cancel(); } catch (RuntimeException ignored) { }
                scanner = null;
            }
            closeListing();
            for (BukkitTask timeout : chunkLoadTimeouts.values()) {
                try { timeout.cancel(); } catch (RuntimeException ignored) { }
            }
            chunkLoadTimeouts.clear();
            for (Slot slot : new ArrayList<>(slots.values())) releaseTickets(slot);
            slots.clear();
            registered.clear();
            chunkLoads.clear();
        }

        @Override
        public void run() {
            if (closed || !plugin.isEnabled()) {
                shutdown();
                return;
            }
            findGenerator();
            if (generator == null) return;
            ticks++;
            int scanned = 0;
            try {
                while (scanned++ < SCANS_PER_TICK) {
                    Path next = nextPath();
                    if (next == null) break;
                    register(next);
                }
            } catch (RuntimeException failure) {
                plugin.getLogger().warning("Deferred metadata job discovery will retry: " + failure);
            }

            if (ticks - lastLog >= 400L) {
                int active = ch.k42.metropolis.generator.PlacementWorkQueue.activeCount(world);
                int waiting = ch.k42.metropolis.generator.PlacementWorkQueue.waitingCount(world);
                if (active > 0 || waiting > 0 || successesSinceLog > 0 || createdSinceLog > 0) {
                    plugin.getLogger().info("Deferred metadata placement work: active=" + active
                            + ", waiting=" + waiting + ", discovered=" + registered.size()
                            + ", created=" + createdSinceLog + ", complete=" + successesSinceLog
                            + ", loadFailures=" + loadFailuresSinceLog);
                }
                lastLog = ticks;
                createdSinceLog = 0L;
                successesSinceLog = 0L;
                loadFailuresSinceLog = 0L;
            }

            if (fullSweepComplete && iterator == null) {
                synchronized (this) {
                    if (scanner != null) {
                        scanner.cancel();
                        scanner = null;
                    }
                }
            }
        }
    }
}

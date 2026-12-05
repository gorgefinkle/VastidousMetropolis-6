package ch.k42.metropolis.grid.urbanGrid.clipboard;

import ch.k42.metropolis.grid.common.Factory;
import ch.k42.metropolis.grid.urbanGrid.enums.ContextType;
import ch.k42.metropolis.grid.urbanGrid.enums.Direction;
import ch.k42.metropolis.grid.urbanGrid.enums.RoadType;
import ch.k42.metropolis.grid.urbanGrid.enums.SchematicType;
import ch.k42.metropolis.grid.urbanGrid.config.SchematicConfig;
import ch.k42.metropolis.minions.Cartesian2D;
import ch.k42.metropolis.minions.Minions;
import ch.k42.metropolis.plugin.MetropolisPlugin;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.bukkit.WorldEditPlugin;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.NoSuchAlgorithmException;
import java.util.stream.Stream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.plugin.PluginManager;

public class ClipboardProviderDB implements ClipboardProvider {
   private static final String WE_PLUGIN = "WorldEdit";
   private static final String SCHEMATIC_FOLDER = "schematics";
   private static final String CACHE_FOLDER = "cache";
   private WorldEdit worldEdit;
   private ClipboardDAO dao;
   private Map<String, Clipboard> clipstore = new HashMap<>();
   private boolean isLoaded = false;

   // ------------------------------------------------------------------
   // Query result caches. getFit()/getRoadFit()/getLandmarkSizes() were
   // each hitting SQLite (via Ebean) on EVERY call -- and getFit() in
   // particular is called on every single placement attempt across the
   // ENTIRE recursive district-partition tree, not occasionally. A server
   // thread dump confirmed this directly: the main thread was repeatedly
   // stuck cycling through Ebean's own per-query debug overhead
   // (DefaultServer.createCallStack(), which captures a full stack trace
   // for every query) and the actual SQLite round-trip
   // (NativeDB.step/reset), all reached through
   // ClipboardDAO.findAllClipboardHashes() <- ClipboardProviderDB.getFit()
   // <- District.placeRandomBuild()/placeRandomBuildForSure().
   //
   // The schematic library is fully static once loadClips() finishes --
   // nothing ever adds, removes, or changes a cached Clipboard afterward
   // -- so every one of these queries' results is deterministic and
   // permanently valid for the rest of the server's run. There's no
   // reason to ever ask the database the same question twice; the first
   // answer is cached in memory (a ConcurrentHashMap, since Bukkit's
   // chunk-populate machinery can invoke this from more than one thread)
   // and reused for every subsequent identical query.
   //
   // IMPORTANT: District.placeRandomRec() and UrbanGrid.carveLandmark()
   // both call clips.removeIf(...) directly on the list a getFit() call
   // returns, as part of their hard-duplicate-rejection retry logic. If
   // getFit() ever handed back the actual list object stored in these
   // caches, that removeIf() would permanently strip a candidate from the
   // SHARED cached result the first time a duplicate got rejected --
   // silently corrupting every future query for that same key, forever,
   // for every district on the map. Every method below stores the built
   // list in its cache, then returns a FRESH COPY of it -- on every call,
   // hit or miss -- so callers are always free to mutate their own copy
   // without touching what's cached.
   private final Map<RoadType, List<Clipboard>> roadFitCache = new ConcurrentHashMap<>();
   private final Map<FitKey, List<Clipboard>> fitCache = new ConcurrentHashMap<>();
   private final Map<OceanFitKey, List<Clipboard>> oceanFitCache = new ConcurrentHashMap<>();
   private final Map<AllKey, List<Clipboard>> allCache = new ConcurrentHashMap<>();
   private final Map<LandmarkSizeKey, List<Cartesian2D>> landmarkSizeCache = new ConcurrentHashMap<>();

   @Override
   public void loadClips(MetropolisPlugin plugin) throws FileNotFoundException {
      if (!this.assertWorldEditLoaded()) {
         throw new ClipboardProviderDB.PluginNotFoundException("Couldn't find WorldEdit plugin.");
      }

      this.dao = new ClipboardDAO(plugin);
      File pluginFolder = plugin.getDataFolder();
      Minions.i("looking for PluginFolder");
      if (!pluginFolder.isDirectory()) {
         pluginFolder.mkdir();
      }

      ClipboardImporter importer = new ClipboardImporter();
      importer.importSchematics();
      ClipboardImporter var10 = null;
      ClipboardLoader loader = Factory.getDefaultLoader(this.dao);
      this.clipstore = loader.loadSchematics(null, null);
      Minions.i("loaded clips");

      for (String clip : this.clipstore.keySet()) {
         Minions.d("clipstore: " + clip);
      }

      for (String clip : this.dao.findAllClipboardHashes()) {
         Minions.d("dao hash: " + clip);
      }

      this.isLoaded = true;
   }

   /**
    * PlotWorld is built from every retained original import snapshot, not the
    * persistent directional cache. This mirrors the cache library's
    * content-addressed identity: equal original schematic bytes map to one
    * catalogue entry, while distinct revisions remain distinct assets.
    */
   @Override
   public List<SchematicSource> getInitialSchematicSources() {
      List<File> snapshots = listOriginalSourceSnapshots();
      if (snapshots.isEmpty()) {
         throw new IllegalStateException("No original .schem files were found in plugins/Metropolis/import or done.");
      }

      Map<String, SchematicSource> sourceByHash = new LinkedHashMap<>();
      Map<String, String> sortNameByHash = new HashMap<>();
      for (File snapshot : snapshots) {
         List<File> schematics = listOriginalSchematics(snapshot);
         if (schematics.isEmpty()) continue;

         // Build a separate config index for each completed import snapshot.
         // This prevents same-named assets from different imports from
         // accidentally inheriting another snapshot's JSON metadata.
         Map<String, ConfigBinding> configByName = new HashMap<>();
         for (File jsonFile : listJsonFiles(snapshot)) {
            SchematicConfig config = SchematicConfig.fromFile(jsonFile);
            if (config == null) continue;
            ConfigBinding binding = new ConfigBinding(jsonFile, config);
            if (!"CONFIG.json".equalsIgnoreCase(jsonFile.getName())) {
               registerConfigAlias(configByName, jsonFile.getName(), binding);
            }
            for (String declared : config.getSchematics()) {
               if (declared == null || declared.isBlank()) continue;
               registerConfigAlias(configByName, declared, binding);
               registerConfigAlias(configByName, new File(declared).getName(), binding);
            }
         }

         for (File schematic : schematics) {
            ConfigBinding binding = resolveSourceConfig(schematic, configByName);
            if (binding == null) {
               throw new IllegalStateException("No original JSON config maps to schematic '" + schematic.getName()
                       + "' in completed import snapshot " + snapshot.getAbsolutePath()
                       + ". PlotWorld requires the original pre-rotation schematic and its owning config.");
            }
            String hash = sourceContentHash(schematic);
            SchematicSource existing = sourceByHash.get(hash);
            if (existing != null && !existing.originalFileName().equals(schematic.getName())) {
               throw new IllegalStateException("Different original schematic filenames share content hash " + hash
                       + ": " + existing.originalFileName() + " and " + schematic.getName()
                       + ". Refusing to collapse two differently named source assets.");
            }

            // A later completed snapshot may intentionally revise the config
            // for identical schematic bytes. Keep the latest exact original
            // config while retaining a single catalogue entry for that content.
            sourceByHash.put(hash, new SchematicSource(schematic, binding.file));
            String displayName = binding.config.getBuildName();
            if (displayName == null || displayName.isBlank()) displayName = schematic.getName();
            sortNameByHash.put(hash, displayName.toLowerCase(java.util.Locale.ROOT));
         }
      }

      if (sourceByHash.isEmpty()) {
         throw new IllegalStateException("No original .schem files were discovered in the retained import snapshots.");
      }

      List<Map.Entry<String, SchematicSource>> ordered = new ArrayList<>(sourceByHash.entrySet());
      ordered.sort(Comparator
              .comparing((Map.Entry<String, SchematicSource> entry) -> sortNameByHash.get(entry.getKey()))
              .thenComparing(entry -> entry.getValue().originalFileName().toLowerCase(java.util.Locale.ROOT))
              .thenComparing(Map.Entry::getKey));
      List<SchematicSource> result = ordered.stream().map(Map.Entry::getValue).toList();
      Minions.i("PlotWorld discovered " + result.size() + " original pre-rotation schematics across "
              + snapshots.size() + " retained import snapshot(s); no plugins/Metropolis/cache files were read.");
      return List.copyOf(result);
   }

   /**
    * Preserve the same accumulated source inventory as the ordinary cache
    * loader. Each import folder is retained under done/import or done/import-
    * <timestamp>; all non-empty snapshots participate. A still-populated
    * import/ folder is included last because it represents the newest set if
    * Windows prevented the importer from moving it.
    */
   private static List<File> listOriginalSourceSnapshots() {
      List<File> snapshots = new ArrayList<>();
      File doneRoot = new File("plugins/Metropolis/done");
      File[] folders = doneRoot.listFiles(File::isDirectory);
      if (folders != null) {
         java.util.Arrays.stream(folders)
                 .filter(folder -> folder.getName().equalsIgnoreCase("import")
                         || folder.getName().toLowerCase(java.util.Locale.ROOT).startsWith("import-"))
                 .filter(folder -> !listOriginalSchematics(folder).isEmpty())
                 .sorted(Comparator.comparingLong(ClipboardProviderDB::snapshotOrder)
                         .thenComparing(File::getName))
                 .forEach(snapshots::add);
      }

      // Also accept a manually arranged done/ root, but only when it has no
      // named import snapshots to prevent recursively double-counting them.
      if (snapshots.isEmpty() && !listOriginalSchematics(doneRoot).isEmpty()) {
         snapshots.add(doneRoot);
      }

      File importRoot = new File("plugins/Metropolis/import");
      if (!listOriginalSchematics(importRoot).isEmpty()) {
         snapshots.add(importRoot);
      }
      return List.copyOf(snapshots);
   }

   private static long snapshotOrder(File folder) {
      String name = folder.getName();
      if (name.regionMatches(true, 0, "import-", 0, 7)) {
         try {
            return Long.parseLong(name.substring(7));
         } catch (NumberFormatException ignored) {
            // A manually named import-* folder falls back to its filesystem timestamp.
         }
      }
      return folder.lastModified();
   }

   private static List<File> listOriginalSchematics(File root) {
      if (root == null || !root.isDirectory()) return List.of();
      try (Stream<Path> paths = Files.walk(root.toPath())) {
         return paths.filter(Files::isRegularFile)
                 .filter(path -> path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".schem"))
                 .map(Path::toFile)
                 .sorted(Comparator.comparing(File::getAbsolutePath))
                 .toList();
      } catch (IOException failure) {
         throw new IllegalStateException("Could not scan original schematic folder " + root, failure);
      }
   }

   private static List<File> listJsonFiles(File root) {
      if (root == null || !root.isDirectory()) return List.of();
      try (Stream<Path> paths = Files.walk(root.toPath())) {
         return paths.filter(Files::isRegularFile)
                 .filter(path -> path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".json"))
                 .map(Path::toFile)
                 .sorted(Comparator.comparing(File::getAbsolutePath))
                 .toList();
      } catch (IOException failure) {
         throw new IllegalStateException("Could not scan original JSON configs under " + root, failure);
      }
   }

   private static void registerConfigAlias(Map<String, ConfigBinding> aliases,
                                            String key, ConfigBinding binding) {
      if (key == null || key.isBlank()) return;
      String normalized = normalizeConfigKey(key);
      ConfigBinding previous = aliases.putIfAbsent(normalized, binding);
      if (previous != null && !previous.file.equals(binding.file)) {
         throw new IllegalStateException("Two original JSON configs claim the same schematic key '" + key
                 + "': " + previous.file + " and " + binding.file
                 + ". Refusing to choose an arbitrary source config.");
      }
   }

   private static String normalizeConfigKey(String key) {
      return key.trim().replace('\\', '/').toLowerCase(java.util.Locale.ROOT);
   }

   private static ConfigBinding resolveSourceConfig(File schematic,
                                                     Map<String, ConfigBinding> aliases) {
      String name = schematic.getName();
      String base = name.toLowerCase(java.util.Locale.ROOT).endsWith(".schem")
              ? name.substring(0, name.length() - ".schem".length()) : name;
      for (String candidate : List.of(name, name + ".json", base + ".schematic", base + ".json")) {
         ConfigBinding binding = aliases.get(normalizeConfigKey(candidate));
         if (binding != null) return binding;
      }
      return null;
   }

   private static String sourceContentHash(File schematic) {
      try {
         return Minions.getMD5Checksum(schematic);
      } catch (IOException | NoSuchAlgorithmException failure) {
         throw new IllegalStateException("Could not fingerprint original schematic " + schematic, failure);
      }
   }

   private record ConfigBinding(File file, SchematicConfig config) { }

   @Override
   public List<Clipboard> getRoadFit(RoadType roadType) {
      if (!this.isLoaded) {
         Minions.w("Schematics not loaded!");
      }

      List<Clipboard> cached = this.roadFitCache.get(roadType);
      if (cached == null) {
         List<Clipboard> all = new LinkedList<>();
         for (String hash : this.dao.findAllClipboardRoadHashes(roadType)) {
            all.add(this.clipstore.get(hash));
         }

         // Prefer explicitly tagged Clear schematics independently for each
         // road piece. If this exact RoadType has no Clear candidate, retain
         // its ordinary candidates as a guaranteed fallback. Resolve this
         // once per RoadType, then cache the final pool; getRoadFit() is
         // queried for every road/highway chunk during generation.
         List<Clipboard> clear = new LinkedList<>();
         for (Clipboard clip : all) {
            if (clip != null && clip.getConfig() != null && clip.getConfig().isClear()) {
               clear.add(clip);
            }
         }
         cached = clear.isEmpty() ? all : clear;
         this.roadFitCache.put(roadType, cached);
      }

      return new LinkedList<>(cached);
   }

   @Override
   public List<Clipboard> getRoadFit(RoadType roadType, ContextType contextType) {
      return this.getRoadFit(roadType);
   }

   @Override
   public List<Clipboard> getFit(Cartesian2D size, ContextType contextType, SchematicType schematicType, Direction direction) {
      if (!this.isLoaded) {
         Minions.w("Schematics not loaded!");
      }

      FitKey key = new FitKey(size.X, size.Y, contextType, schematicType, direction);
      List<Clipboard> cached = this.fitCache.get(key);
      if (cached == null) {
         List<Clipboard> clips = new LinkedList<>();
         for (String hash : this.dao.findAllClipboardHashes(size, contextType, schematicType, direction)) {
            clips.add(this.clipstore.get(hash));
         }
         this.fitCache.put(key, clips);
         cached = clips;
      }

      return new LinkedList<>(cached);
   }

   @Override
   public List<Clipboard> getAll(ContextType contextType, SchematicType schematicType, Direction direction) {
      if (!this.isLoaded) {
         Minions.w("Schematics not loaded!");
      }

      AllKey key = new AllKey(contextType, schematicType, direction);
      List<Clipboard> cached = this.allCache.get(key);
      if (cached == null) {
         List<Clipboard> clips = new LinkedList<>();
         for (String hash : this.dao.findAllClipboardHashes(contextType, schematicType, direction)) {
            Clipboard clip = this.clipstore.get(hash);
            if (clip != null) {
               clips.add(clip);
            }
         }
         this.allCache.put(key, clips);
         cached = clips;
      }

      return new LinkedList<>(cached);
   }

   @Override
   public List<Clipboard> getFitForOcean(Cartesian2D size, String depthTier, SchematicType schematicType, Direction direction) {
      if (!this.isLoaded) {
         Minions.w("Schematics not loaded!");
      }

      // Its own dedicated cache/key -- NOT FitKey. FitKey's shape here would
      // have been (size.X, size.Y, null, schematicType, direction), which is
      // EXACTLY what the 4-arg getFit(size, schematicType, roadDir) below
      // already builds for its own context-free (road) lookups -- same size,
      // same schematicType, same direction is a completely realistic
      // collision (e.g. a 1x1 BUILD with Direction.NONE, which boats always
      // request). The two caches would have silently overwritten each
      // other's entries. depthTier has to be part of the key too: it was
      // missing entirely before, so the tier of whichever call happened to
      // run first "won" the cache for every (size,type,direction) triple and
      // every other tier kept reading that same, wrong, stale list back.
      OceanFitKey key = new OceanFitKey(size.X, size.Y, depthTier, schematicType, direction);
      List<Clipboard> cached = this.oceanFitCache.get(key);
      if (cached == null) {
         List<Clipboard> clips = new LinkedList<>();
         // Scoped to ContextType.OCEAN, not the context-free query the
         // generic getFit(size, schematicType, roadDir) below uses -- an
         // ordinary land building never tagged for the ocean at all (which
         // is every schematic that predates this feature) has no depthTier
         // set, and this method used to treat a null configTier as "matches
         // any tier requested" with NO context filter ahead of it, so any
         // such building was a valid "boat" candidate in open water. Scoping
         // to OCEAN first means only schematics someone actually tagged for
         // the ocean are ever considered; a null depthTier among THOSE is a
         // reasonable "works at any depth" boat, not an accident.
         // Size is deliberately NOT part of the DB query: the importer stores
         // (width >> 4, length >> 4), so a boat that isn't exactly 16-31
         // blocks on both axes never had a (1,1) row and could never match.
         // OceanBoatPlacer checks the real footprint against the water itself.
         for (String hash : this.dao.findAllClipboardHashes(ContextType.OCEAN, schematicType, direction)) {
            Clipboard clip = this.clipstore.get(hash);
            if (clip != null) {
               if (oceanTierMatches(clip.getConfig().getDepthTier(), depthTier)) {
                  clips.add(clip);
               }
            }
         }
         this.oceanFitCache.put(key, clips);
         cached = clips;
      }

      return new LinkedList<>(cached);
   }

   /**
    * Case-insensitive depthTier match. CONFIG.json uses MID/DEEP/SHALLOW while
    * OceanDepthTier strings are shore/mid/deep, so SHALLOW is treated as
    * SHORE. A missing tier means "any depth".
    */
   private static boolean oceanTierMatches(String configTier, String requestedTier) {
      if (configTier == null || configTier.trim().isEmpty()) {
         return true;
      }
      String c = configTier.trim();
      if (c.equalsIgnoreCase("shallow")) {
         c = "shore";
      }
      return c.equalsIgnoreCase(requestedTier);
   }

   @Override
   public List<Clipboard> getFit(Cartesian2D size, SchematicType schematicType, Direction roadDir) {
      if (!this.isLoaded) {
         Minions.w("Schematics not loaded!");
      }

      // Same cache/key shape as the 4-arg getFit() above, with contextType
      // simply left null -- FitKey's equals()/hashCode() treat that as its
      // own distinct, stable key (via Objects.equals/Objects.hashCode,
      // both null-safe), so context-free queries and context-scoped ones
      // never collide with each other.
      FitKey key = new FitKey(size.X, size.Y, null, schematicType, roadDir);
      List<Clipboard> cached = this.fitCache.get(key);
      if (cached == null) {
         List<Clipboard> clips = new LinkedList<>();
         for (String hash : this.dao.findAllClipboardHashes(size, schematicType, roadDir)) {
            clips.add(this.clipstore.get(hash));
         }
         this.fitCache.put(key, clips);
         cached = clips;
      }

      return new LinkedList<>(cached);
   }

   @Override
   public List<Cartesian2D> getLandmarkSizes(int minChunkSize, ContextType context, SchematicType schematicType, Cartesian2D maxFit) {
      if (!this.isLoaded) {
         Minions.w("Schematics not loaded!");
      }

      LandmarkSizeKey key = new LandmarkSizeKey(minChunkSize, context, schematicType, maxFit.X, maxFit.Y);
      List<Cartesian2D> cached = this.landmarkSizeCache.get(key);
      if (cached == null) {
         // Dedup by value: a schematic with multiple direction rotations
         // produces one DB row per rotation, all sharing the same size.
         // Without dedup a building with 4 rotations would be 4x as
         // likely to have its size picked as one with a single rotation
         // -- rotation availability is re-checked later via getFit() with
         // the actual computed direction anyway. Cartesian2D has no
         // equals()/hashCode(), so a Set<Cartesian2D> would dedup by
         // object identity and do nothing here -- key on the packed X/Y
         // pair instead.
         List<Cartesian2D> raw = this.dao.findLandmarkSizes(minChunkSize, context, schematicType, maxFit);
         Set<Long> seen = new LinkedHashSet<>();
         List<Cartesian2D> distinct = new ArrayList<>();
         for (Cartesian2D size : raw) {
            long packed = (((long) size.X) << 32) | (size.Y & 0xFFFFFFFFL);
            if (seen.add(packed)) {
               distinct.add(size);
            }
         }
         this.landmarkSizeCache.put(key, distinct);
         cached = distinct;
      }

      return new ArrayList<>(cached);
   }

   @Override
   public Set<String> findNearbyLandmarkCloneKeys(String worldName, int tileX, int tileZ, int landmarkCloneRadius) {
      // Deliberately NOT cached, unlike getLandmarkSizes()/getFit() above --
      // this reflects a small, rarely-hit, and constantly-changing placement
      // log (every landmark carved anywhere invalidates it), not the static
      // schematic library those caches are built for. Landmark attempts are
      // rare enough (gated by landmarkAttemptChancePercent/landmarkMaxPerGrid)
      // that a plain per-call query is in no danger of repeating the
      // getFit() hot-path problem described above.
      return this.dao.findNearbyLandmarkCloneKeys(worldName, tileX, tileZ, landmarkCloneRadius);
   }

   @Override
   public void storeLandmarkPlacement(String worldName, String groupId, int tileX, int tileZ) {
      this.dao.storeLandmarkPlacement(worldName, groupId, tileX, tileZ);
   }

   private boolean assertWorldEditLoaded() {
      WorldEditPlugin worldEditPlugin = null;
      PluginManager pm = Bukkit.getServer().getPluginManager();
      worldEditPlugin = (WorldEditPlugin)pm.getPlugin("WorldEdit");
      if (worldEditPlugin == null) {
         Minions.w("No WorldEdit found!");
         return false;
      }

      if (!pm.isPluginEnabled(worldEditPlugin)) {
         pm.enablePlugin(worldEditPlugin);
      }

      this.worldEdit = worldEditPlugin.getWorldEdit();
      return true;
   }

   public static class PluginNotFoundException extends RuntimeException {
      public PluginNotFoundException(String message) {
         super(message);
      }
   }

   /**
    * Cache key for both getFit() overloads. Stores size.X/size.Y as plain
    * ints rather than holding the Cartesian2D object itself -- Cartesian2D
    * has no equals()/hashCode() (confirmed elsewhere in this codebase,
    * e.g. getLandmarkSizes()'s manual dedup above), so using it directly
    * as or within a HashMap key would silently fall back to identity
    * equality and never actually hit the cache. contextType is nullable
    * (the 3-arg, context-free getFit() overload passes null) and handled
    * null-safely throughout via Objects.equals()/Objects.hashCode().
    */
   private static final class AllKey {
      private final ContextType contextType;
      private final SchematicType schematicType;
      private final Direction direction;

      private AllKey(ContextType contextType, SchematicType schematicType, Direction direction) {
         this.contextType = contextType;
         this.schematicType = schematicType;
         this.direction = direction;
      }

      @Override
      public boolean equals(Object o) {
         if (this == o) {
            return true;
         }
         if (!(o instanceof AllKey)) {
            return false;
         }
         AllKey other = (AllKey) o;
         return this.contextType == other.contextType
                 && this.schematicType == other.schematicType
                 && this.direction == other.direction;
      }

      @Override
      public int hashCode() {
         return Objects.hash(this.contextType, this.schematicType, this.direction);
      }
   }

   private static final class FitKey {
      private final int sizeX;
      private final int sizeY;
      private final ContextType contextType;
      private final SchematicType schematicType;
      private final Direction direction;

      private FitKey(int sizeX, int sizeY, ContextType contextType, SchematicType schematicType, Direction direction) {
         this.sizeX = sizeX;
         this.sizeY = sizeY;
         this.contextType = contextType;
         this.schematicType = schematicType;
         this.direction = direction;
      }

      @Override
      public boolean equals(Object o) {
         if (this == o) {
            return true;
         }
         if (!(o instanceof FitKey)) {
            return false;
         }
         FitKey other = (FitKey) o;
         return this.sizeX == other.sizeX
                 && this.sizeY == other.sizeY
                 && this.contextType == other.contextType
                 && this.schematicType == other.schematicType
                 && this.direction == other.direction;
      }

      @Override
      public int hashCode() {
         return Objects.hash(this.sizeX, this.sizeY, this.contextType, this.schematicType, this.direction);
      }
   }

   /**
    * Cache key for getLandmarkSizes(). Same reasoning as FitKey -- stores
    * maxFit.X/maxFit.Y as plain ints rather than holding the Cartesian2D
    * object, since Cartesian2D has no value-based equals()/hashCode().
    */
   private static final class LandmarkSizeKey {
      private final int minChunkSize;
      private final ContextType context;
      private final SchematicType schematicType;
      private final int maxFitX;
      private final int maxFitY;

      private LandmarkSizeKey(int minChunkSize, ContextType context, SchematicType schematicType, int maxFitX, int maxFitY) {
         this.minChunkSize = minChunkSize;
         this.context = context;
         this.schematicType = schematicType;
         this.maxFitX = maxFitX;
         this.maxFitY = maxFitY;
      }

      @Override
      public boolean equals(Object o) {
         if (this == o) {
            return true;
         }
         if (!(o instanceof LandmarkSizeKey)) {
            return false;
         }
         LandmarkSizeKey other = (LandmarkSizeKey) o;
         return this.minChunkSize == other.minChunkSize
                 && this.maxFitX == other.maxFitX
                 && this.maxFitY == other.maxFitY
                 && this.context == other.context
                 && this.schematicType == other.schematicType;
      }

      @Override
      public int hashCode() {
         return Objects.hash(this.minChunkSize, this.context, this.schematicType, this.maxFitX, this.maxFitY);
      }
   }

   /**
    * Cache key for getFitForOcean() -- its own class rather than reusing
    * FitKey, since FitKey has no depthTier field and, with contextType left
    * null the way getFitForOcean() used to build one, is indistinguishable
    * from the 4-arg getFit(size, schematicType, roadDir)'s own key shape.
    * See getFitForOcean()'s own comment for what that collision meant.
    */
   private static final class OceanFitKey {
      private final int sizeX;
      private final int sizeY;
      private final String depthTier;
      private final SchematicType schematicType;
      private final Direction direction;

      private OceanFitKey(int sizeX, int sizeY, String depthTier, SchematicType schematicType, Direction direction) {
         this.sizeX = sizeX;
         this.sizeY = sizeY;
         this.depthTier = depthTier;
         this.schematicType = schematicType;
         this.direction = direction;
      }

      @Override
      public boolean equals(Object o) {
         if (this == o) {
            return true;
         }
         if (!(o instanceof OceanFitKey)) {
            return false;
         }
         OceanFitKey other = (OceanFitKey) o;
         return this.sizeX == other.sizeX
                 && this.sizeY == other.sizeY
                 && Objects.equals(this.depthTier, other.depthTier)
                 && this.schematicType == other.schematicType
                 && this.direction == other.direction;
      }

      @Override
      public int hashCode() {
         return Objects.hash(this.sizeX, this.sizeY, this.depthTier, this.schematicType, this.direction);
      }
   }
}

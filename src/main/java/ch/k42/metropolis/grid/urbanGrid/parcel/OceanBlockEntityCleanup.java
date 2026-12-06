package ch.k42.metropolis.grid.urbanGrid.parcel;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import org.bukkit.Chunk;

/**
 * Removes lazy/pending and live block-entity entries before OceanParcel overwrites
 * a complete column. Paper's LevelChunk.removeBlockEntity also clears its
 * pendingBlockEntities map; using it before setType prevents stale tile NBT
 * from being promoted against a WATER block during chunk population.
 *
 * The Bukkit API intentionally does not expose this low-level chunk operation,
 * so the Paper 26.2 CraftChunk/LevelChunk bridge is resolved once by reflection.
 */
final class OceanBlockEntityCleanup {
    private static volatile Access cachedAccess;

    private OceanBlockEntityCleanup() { }

    static int highestReplacedY(int currentTop, int buildHeight) {
        return Math.max(currentTop, buildHeight + 2);
    }

    static void clearColumn(Chunk chunk, int x, int z, int minY, int maxY) {
        if (chunk == null) throw new IllegalArgumentException("Ocean block-entity cleanup requires its owning chunk.");
        if (maxY < minY) return;

        try {
            Access access = accessFor(chunk);
            Object levelChunk = access.chunkHandle.invoke(chunk);
            if (levelChunk == null) {
                throw new IllegalStateException("Paper returned no LevelChunk for the ocean column's owning chunk.");
            }

            Object mutablePosition = access.mutablePositionConstructor == null
                    ? null : access.mutablePositionConstructor.newInstance();
            for (int y = minY; y <= maxY; y++) {
                Object position;
                if (mutablePosition != null) {
                    access.mutablePositionSetter.invoke(mutablePosition, x, y, z);
                    position = mutablePosition;
                } else {
                    position = access.positionConstructor.newInstance(x, y, z);
                }
                // Paper removes both instantiated entities and their pending NBT entry here.
                access.removeBlockEntity.invoke(levelChunk, position);
            }
        } catch (InvocationTargetException failure) {
            Throwable cause = failure.getCause() == null ? failure : failure.getCause();
            throw new IllegalStateException("Paper could not clear pending block-entity data in ocean column "
                    + x + "," + z + " from Y=" + minY + " through Y=" + maxY + ".", cause);
        } catch (ReflectiveOperationException | SecurityException failure) {
            throw new IllegalStateException("Could not access Paper's LevelChunk block-entity cleanup API for ocean column "
                    + x + "," + z + ". Refusing to overwrite the column with potentially stale tile NBT.", failure);
        }
    }

    private static Access accessFor(Chunk chunk) throws ReflectiveOperationException {
        Access access = cachedAccess;
        if (access != null && access.chunkType.isInstance(chunk)) return access;
        synchronized (OceanBlockEntityCleanup.class) {
            access = cachedAccess;
            if (access != null && access.chunkType.isInstance(chunk)) return access;

            Method chunkHandle = chunk.getClass().getMethod("getHandle");
            Object handle = chunkHandle.invoke(chunk);
            if (handle == null) throw new IllegalStateException("CraftChunk.getHandle() returned null.");

            Class<?> blockPosClass = Class.forName("net.minecraft.core.BlockPos");
            Method removeBlockEntity = handle.getClass().getMethod("removeBlockEntity", blockPosClass);

            Constructor<?> mutableConstructor = null;
            Method mutableSetter = null;
            Constructor<?> immutableConstructor = null;
            try {
                Class<?> mutableClass = Class.forName("net.minecraft.core.BlockPos$MutableBlockPos");
                mutableConstructor = mutableClass.getConstructor();
                mutableSetter = mutableClass.getMethod("set", int.class, int.class, int.class);
            } catch (ClassNotFoundException | NoSuchMethodException unavailableMutablePosition) {
                // A normal immutable BlockPos is the compatibility fallback.
                immutableConstructor = blockPosClass.getConstructor(int.class, int.class, int.class);
            }

            access = new Access(chunk.getClass(), chunkHandle, removeBlockEntity,
                    mutableConstructor, mutableSetter, immutableConstructor);
            cachedAccess = access;
            return access;
        }
    }

    private static final class Access {
        private final Class<?> chunkType;
        private final Method chunkHandle;
        private final Method removeBlockEntity;
        private final Constructor<?> mutablePositionConstructor;
        private final Method mutablePositionSetter;
        private final Constructor<?> positionConstructor;

        private Access(Class<?> chunkType, Method chunkHandle, Method removeBlockEntity,
                       Constructor<?> mutablePositionConstructor, Method mutablePositionSetter,
                       Constructor<?> positionConstructor) {
            this.chunkType = chunkType;
            this.chunkHandle = chunkHandle;
            this.removeBlockEntity = removeBlockEntity;
            this.mutablePositionConstructor = mutablePositionConstructor;
            this.mutablePositionSetter = mutablePositionSetter;
            this.positionConstructor = positionConstructor;
        }
    }
}

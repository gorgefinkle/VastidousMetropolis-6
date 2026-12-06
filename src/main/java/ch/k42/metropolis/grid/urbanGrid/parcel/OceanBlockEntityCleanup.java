package ch.k42.metropolis.grid.urbanGrid.parcel;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import org.bukkit.Chunk;

/**
 * Removes lazy/pending and live block-entity entries before OceanParcel overwrites
 * a complete column. Paper's LevelChunk.removeBlockEntity also clears its
 * pendingBlockEntities map; using it before setType prevents stale tile NBT
 * from being promoted against a WATER block during chunk population.
 *
 * Paper 26.2 changed CraftChunk#getHandle() to getHandle(ChunkStatus). Resolve
 * that exact FULL-status signature without linking Metropolis to CraftBukkit.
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
            Object levelChunk = access.chunkHandleArgument == null
                    ? access.chunkHandle.invoke(chunk)
                    : access.chunkHandle.invoke(chunk, access.chunkHandleArgument);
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
                // Paper removes both instantiated entities and their pending NBT entry.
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

    /**
     * Resolve the CraftChunk bridge. Legacy Paper exposes getHandle(); Paper 26.2
     * exposes getHandle(ChunkStatus), and callers must request FULL for a loaded
     * chunk so the returned access object owns live and pending block entities.
     */
    static Method resolveChunkHandleMethod(Class<?> chunkType, Class<?> chunkStatusType)
            throws NoSuchMethodException {
        try {
            return chunkType.getMethod("getHandle");
        } catch (NoSuchMethodException noLegacyMethod) {
            if (chunkStatusType == null) throw noLegacyMethod;
            return chunkType.getMethod("getHandle", chunkStatusType);
        }
    }

    private static Access accessFor(Chunk chunk) throws ReflectiveOperationException {
        Access access = cachedAccess;
        if (access != null && access.chunkType.isInstance(chunk)) return access;
        synchronized (OceanBlockEntityCleanup.class) {
            access = cachedAccess;
            if (access != null && access.chunkType.isInstance(chunk)) return access;

            Method chunkHandle;
            Object chunkHandleArgument = null;
            try {
                chunkHandle = resolveChunkHandleMethod(chunk.getClass(), null);
            } catch (NoSuchMethodException noLegacyMethod) {
                Class<?> chunkStatusClass = Class.forName("net.minecraft.world.level.chunk.status.ChunkStatus");
                Field fullStatus = chunkStatusClass.getField("FULL");
                chunkHandleArgument = fullStatus.get(null);
                chunkHandle = resolveChunkHandleMethod(chunk.getClass(), chunkStatusClass);
            }

            Object handle = chunkHandleArgument == null
                    ? chunkHandle.invoke(chunk)
                    : chunkHandle.invoke(chunk, chunkHandleArgument);
            if (handle == null) throw new IllegalStateException("CraftChunk returned a null full chunk handle.");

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

            access = new Access(chunk.getClass(), chunkHandle, chunkHandleArgument, removeBlockEntity,
                    mutableConstructor, mutableSetter, immutableConstructor);
            cachedAccess = access;
            return access;
        }
    }

    private static final class Access {
        private final Class<?> chunkType;
        private final Method chunkHandle;
        private final Object chunkHandleArgument;
        private final Method removeBlockEntity;
        private final Constructor<?> mutablePositionConstructor;
        private final Method mutablePositionSetter;
        private final Constructor<?> positionConstructor;

        private Access(Class<?> chunkType, Method chunkHandle, Object chunkHandleArgument,
                       Method removeBlockEntity, Constructor<?> mutablePositionConstructor,
                       Method mutablePositionSetter, Constructor<?> positionConstructor) {
            this.chunkType = chunkType;
            this.chunkHandle = chunkHandle;
            this.chunkHandleArgument = chunkHandleArgument;
            this.removeBlockEntity = removeBlockEntity;
            this.mutablePositionConstructor = mutablePositionConstructor;
            this.mutablePositionSetter = mutablePositionSetter;
            this.positionConstructor = positionConstructor;
        }
    }
}

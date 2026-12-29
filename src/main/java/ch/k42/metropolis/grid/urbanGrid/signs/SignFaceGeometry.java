package ch.k42.metropolis.grid.urbanGrid.signs;

import org.bukkit.Location;

/**
 * Shared text anchors derived from the actual Blockbench item geometry and
 * CraftEngine item-renderer transforms in metropolis_signs/configuration/blocks/municipal_signs.yml.
 */
public final class SignFaceGeometry {
    public static final double TEXT_CLEARANCE_BLOCKS = 0.025d;

    // Highway yellow plane: x=14.75 in the item model around pivot x=8,
    // i.e. 6.75/16 blocks from the item origin. CraftEngine places the
    // item origin 1.25/16 inside the block edge, so the rendered face is
    // exactly 0.5 blocks from the block centre (the block boundary).
    public static final double HIGHWAY_MODEL_FACE_FROM_ITEM_ORIGIN = 6.75d / 16.0d;
    public static final double HIGHWAY_RENDERER_INSET_FROM_BLOCK_EDGE = 1.25d / 16.0d;
    public static final double HIGHWAY_FACE_FROM_BLOCK_CENTER =
            HIGHWAY_MODEL_FACE_FROM_ITEM_ORIGIN + HIGHWAY_RENDERER_INSET_FROM_BLOCK_EDGE;
    // The outer yellow board spans model Y=3.0..13.3, so the face/text
    // center is 8.15 model units, not the block's nominal 8.0 midpoint.
    public static final double HIGHWAY_FACE_CENTER_Y_MODEL_UNITS = 8.15d;

    // STOP red face: x=10.5 around the model's x=8 pivot, or 2.5/16
    // blocks from the custom block's centred item-renderer origin.
    public static final double STOP_MODEL_FACE_FROM_ITEM_ORIGIN = 2.5d / 16.0d;
    public static final double STOP_FACE_CENTER_Y_MODEL_UNITS = 9.15d;
    public static final double MODEL_UNITS_PER_BLOCK = 16.0d;

    private SignFaceGeometry() { }

    public static Location highwayTextFace(Location blockLocation, int normalX, int normalZ) {
        return blockLocation.clone().add(0.5d,
                        HIGHWAY_FACE_CENTER_Y_MODEL_UNITS / MODEL_UNITS_PER_BLOCK, 0.5d)
                .add(normalX * HIGHWAY_FACE_FROM_BLOCK_CENTER, 0.0d,
                        normalZ * HIGHWAY_FACE_FROM_BLOCK_CENTER)
                .add(normalX * TEXT_CLEARANCE_BLOCKS, 0.0d,
                        normalZ * TEXT_CLEARANCE_BLOCKS);
    }

    public static Location stopTextFace(Location blockLocation, int normalX, int normalZ) {
        return blockLocation.clone().add(0.5d,
                        STOP_FACE_CENTER_Y_MODEL_UNITS / MODEL_UNITS_PER_BLOCK, 0.5d)
                .add(normalX * STOP_MODEL_FACE_FROM_ITEM_ORIGIN, 0.0d,
                        normalZ * STOP_MODEL_FACE_FROM_ITEM_ORIGIN)
                .add(normalX * TEXT_CLEARANCE_BLOCKS, 0.0d,
                        normalZ * TEXT_CLEARANCE_BLOCKS);
    }
}

package ch.k42.metropolis.grid.urbanGrid.signs;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Reads the explicitly authored eastfaceindicator from the exact STOP item
 * model packaged with CraftEngine. The indicator is the one canonical text
 * plane for intersection and cutout STOP signs; do not infer the face from
 * whichever red sub-element happens to be largest.
 */
final class StopSignFaceGeometry {
    private static final String RESOURCE =
            "craftengine/metropolis_signs/assets/metropolis/models/item/stop_sign.json";
    private static final double MODEL_CENTER = 8.0d;

    private final double facePlaneOffsetModelUnits;
    private final double centerYModelUnits;
    private final double tangentOffsetModelUnits;

    private StopSignFaceGeometry(double facePlaneOffsetModelUnits,
                                 double centerYModelUnits,
                                 double tangentOffsetModelUnits) {
        this.facePlaneOffsetModelUnits = facePlaneOffsetModelUnits;
        this.centerYModelUnits = centerYModelUnits;
        this.tangentOffsetModelUnits = tangentOffsetModelUnits;
    }

    double facePlaneOffsetModelUnits() { return facePlaneOffsetModelUnits; }
    double centerYModelUnits() { return centerYModelUnits; }
    double tangentOffsetModelUnits() { return tangentOffsetModelUnits; }

    static StopSignFaceGeometry load(ClassLoader loader) {
        try (InputStream stream = loader.getResourceAsStream(RESOURCE)) {
            if (stream == null) {
                throw new IllegalStateException("Packaged STOP item model is missing: " + RESOURCE);
            }
            JsonObject model = JsonParser.parseReader(
                    new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            return fromModel(model);
        } catch (IOException | RuntimeException failure) {
            throw new IllegalStateException("Could not resolve the STOP text face from " + RESOURCE, failure);
        }
    }

    static StopSignFaceGeometry fromModel(JsonObject model) {
        JsonArray elements = model.getAsJsonArray("elements");
        if (elements == null || elements.isEmpty()) {
            throw new IllegalArgumentException("STOP model has no elements");
        }

        JsonObject indicator = null;
        for (JsonElement elementValue : elements) {
            if (!elementValue.isJsonObject()) continue;
            JsonObject element = elementValue.getAsJsonObject();
            JsonObject faces = element.has("faces") && element.get("faces").isJsonObject()
                    ? element.getAsJsonObject("faces") : null;
            if (faces == null || !faces.has("east") || !faces.get("east").isJsonObject()) continue;

            JsonObject east = faces.getAsJsonObject("east");
            if (!east.has("texture") || !"#face".equals(east.get("texture").getAsString())) continue;
            if (!element.has("from") || !element.has("to")) continue;

            JsonArray from = element.getAsJsonArray("from");
            JsonArray to = element.getAsJsonArray("to");
            if (from == null || to == null || from.size() != 3 || to.size() != 3) continue;
            double minX = from.get(0).getAsDouble();
            double maxX = to.get(0).getAsDouble();
            double minY = from.get(1).getAsDouble();
            double maxY = to.get(1).getAsDouble();
            double minZ = from.get(2).getAsDouble();
            double maxZ = to.get(2).getAsDouble();
            if (!(maxX > minX && maxY > minY && maxZ > minZ)) continue;

            if (element.has("name")
                    && "eastfaceindicator".equalsIgnoreCase(element.get("name").getAsString())) {
                if (indicator != null) {
                    throw new IllegalArgumentException("STOP model has multiple eastfaceindicator elements");
                }
                indicator = element;
            }
        }

        if (indicator == null) {
            throw new IllegalArgumentException("STOP model is missing its canonical eastfaceindicator (#face)");
        }
        JsonObject selected = indicator;
        JsonArray from = selected.getAsJsonArray("from");
        JsonArray to = selected.getAsJsonArray("to");
        double minX = from.get(0).getAsDouble();
        double maxX = to.get(0).getAsDouble();
        double minY = from.get(1).getAsDouble();
        double maxY = to.get(1).getAsDouble();
        double minZ = from.get(2).getAsDouble();
        double maxZ = to.get(2).getAsDouble();
        return new StopSignFaceGeometry(
                maxX - MODEL_CENTER,
                (minY + maxY) * 0.5d,
                (minZ + maxZ) * 0.5d - MODEL_CENTER);
    }
}

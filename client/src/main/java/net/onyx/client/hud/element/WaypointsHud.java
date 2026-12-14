package net.onyx.client.hud.element;

import net.onyx.client.hud.HudElement;
import net.onyx.client.hud.HudRenderEnv;
import net.onyx.client.render.RenderContext;
import net.onyx.client.util.Json;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Waypoints manager + display. The client itself owns this list (it is
 * client-side data, not game data): waypoints can be added/removed through
 * the HUD editor or config, are rendered here and persist in the config.
 */
public final class WaypointsHud extends HudElement {

    /** One user waypoint (Java 8 form of a record). */
    public static final class Waypoint {
        private final String id;
        private final String name;
        private final double x;
        private final double y;
        private final double z;
        private final String colorHex;

        public Waypoint(String id, String name, double x, double y, double z, String colorHex) {
            this.id = id;
            this.name = name;
            this.x = x;
            this.y = y;
            this.z = z;
            this.colorHex = colorHex;
        }

        public String id() {
            return id;
        }

        public String name() {
            return name;
        }

        public double x() {
            return x;
        }

        public double y() {
            return y;
        }

        public double z() {
            return z;
        }

        public String colorHex() {
            return colorHex;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof Waypoint)) {
                return false;
            }
            Waypoint other = (Waypoint) o;
            return Double.compare(this.x, other.x) == 0
                    && Double.compare(this.y, other.y) == 0
                    && Double.compare(this.z, other.z) == 0
                    && java.util.Objects.equals(this.id, other.id)
                    && java.util.Objects.equals(this.name, other.name)
                    && java.util.Objects.equals(this.colorHex, other.colorHex);
        }

        @Override
        public int hashCode() {
            int result = id == null ? 0 : id.hashCode();
            result = 31 * result + (name == null ? 0 : name.hashCode());
            long xBits = Double.doubleToLongBits(x);
            long yBits = Double.doubleToLongBits(y);
            long zBits = Double.doubleToLongBits(z);
            result = 31 * result + (int) (xBits ^ (xBits >>> 32));
            result = 31 * result + (int) (yBits ^ (yBits >>> 32));
            result = 31 * result + (int) (zBits ^ (zBits >>> 32));
            result = 31 * result + (colorHex == null ? 0 : colorHex.hashCode());
            return result;
        }

        @Override
        public String toString() {
            return "Waypoint[id=" + id + ", name=" + name + ", x=" + x + ", y=" + y + ", z=" + z
                    + ", colorHex=" + colorHex + "]";
        }
    }

    private final List<Waypoint> waypoints = new ArrayList<>();

    public WaypointsHud() {
        super("waypoints", "Waypoints");
        setZOrder(33);
    }

    // ------------------------------------------------------------- waypoint api

    public void addWaypoint(String id, String name, double x, double y, double z, String colorHex) {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("waypoint id is required");
        }
        if (find(id) != null) {
            throw new IllegalArgumentException("waypoint id already exists: " + id);
        }
        waypoints.add(new Waypoint(id, name == null || name.trim().isEmpty() ? id : name, x, y, z, colorHex));
    }

    public void removeWaypoint(String id) {
        Waypoint found = find(id);
        if (found != null) {
            waypoints.remove(found);
        }
    }

    public void clear() {
        waypoints.clear();
    }

    public List<Waypoint> waypoints() {
        // value-independent immutable copy (Java 8 replacement for List.copyOf)
        return Collections.unmodifiableList(new ArrayList<>(waypoints));
    }

    public int waypointCount() {
        return waypoints.size();
    }

    private Waypoint find(String id) {
        for (Waypoint waypoint : waypoints) {
            if (waypoint.id().equals(id)) {
                return waypoint;
            }
        }
        return null;
    }

    // ----------------------------------------------------------------- render

    @Override
    public void renderElement(RenderContext ctx, HudRenderEnv env) {
        List<String> lines = new ArrayList<>();
        if (waypoints.isEmpty()) {
            lines.add("(no waypoints)");
        } else {
            for (Waypoint waypoint : waypoints) {
                lines.add(String.format("%s (%.0f, %.0f, %.0f)", waypoint.name(), waypoint.x(), waypoint.y(),
                        waypoint.z()));
            }
        }
        renderTextPanel(ctx, env, lines);
    }

    // ------------------------------------------------------------ persistence

    @Override
    protected void writeExtra(Map<String, Object> map) {
        List<Object> list = new ArrayList<>();
        for (Waypoint waypoint : waypoints) {
            list.add(Json.obj(
                    "id", waypoint.id(),
                    "name", waypoint.name(),
                    "x", waypoint.x(),
                    "y", waypoint.y(),
                    "z", waypoint.z(),
                    "color", waypoint.colorHex()));
        }
        map.put("waypoints", list);
    }

    @Override
    @SuppressWarnings("unchecked")
    protected void readExtra(Map<String, Object> map) {
        waypoints.clear();
        List<Object> list = Json.getList(map, "waypoints");
        for (Object entry : list) {
            if (entry instanceof Map) {
                Map<String, Object> waypointJson = (Map<String, Object>) entry;
                addWaypoint(
                        Json.getString(waypointJson, "id", null),
                        Json.getString(waypointJson, "name", null),
                        Json.getDouble(waypointJson, "x", 0),
                        Json.getDouble(waypointJson, "y", 0),
                        Json.getDouble(waypointJson, "z", 0),
                        Json.getString(waypointJson, "color", "#A855F7"));
            }
        }
    }

    @Override
    public float defaultWidth() {
        return 120.0f;
    }
}

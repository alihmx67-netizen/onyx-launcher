package net.onyx.client.hud;

import net.onyx.client.perf.PerformanceGuard;
import net.onyx.client.render.RenderContext;
import net.onyx.client.util.Json;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Registry, ordering and rendering of all HUD elements.
 *
 * <p>Rendering honors the {@link PerformanceGuard}: while the game window
 * is hidden nothing is drawn; elements fully outside the viewport are
 * culled; and once the per-frame draw budget is exhausted the remaining
 * (lowest z-order) elements are skipped for that frame. Counters are
 * reported through the guard.</p>
 */
public final class HudManager {

    private final Map<String, HudElement> elements = new LinkedHashMap<>();

    /** Registers an element; duplicate ids are rejected. */
    public void register(HudElement element) {
        if (element == null) {
            throw new IllegalArgumentException("hud element is required");
        }
        if (elements.containsKey(element.id())) {
            throw new IllegalArgumentException("hud element id already registered: " + element.id());
        }
        elements.put(element.id(), element);
    }

    public HudElement byId(String id) {
        return elements.get(id);
    }

    public HudElement byName(String name) {
        if (name == null) {
            return null;
        }
        for (HudElement element : elements.values()) {
            if (element.title().equalsIgnoreCase(name)) {
                return element;
            }
        }
        return null;
    }

    public List<HudElement> all() {
        // value-independent immutable copy (Java 8 replacement for List.copyOf)
        return Collections.unmodifiableList(new ArrayList<>(elements.values()));
    }

    /** Elements sorted by z-order (low first, drawn first = behind). */
    public List<HudElement> sortedByZ() {
        List<HudElement> sorted = new ArrayList<>(elements.values());
        sorted.sort(Comparator.comparingInt(HudElement::zOrder));
        return sorted;
    }

    public int count() {
        return elements.size();
    }

    /** Topmost element whose last-rendered bounds contain the pixel point, or null. */
    public HudElement elementAt(float px, float py) {
        List<HudElement> sorted = sortedByZ();
        HudElement hit = null;
        for (HudElement element : sorted) {
            if (element.containsPoint(px, py)) {
                hit = element; // keep scanning -> highest z-order wins
            }
        }
        return hit;
    }

    // ------------------------------------------------------------- rendering

    /**
     * Renders all enabled elements in z-order under the performance guard.
     * The env's scale factor is set from the guard's screen scale rule.
     */
    public void renderAll(RenderContext ctx, HudRenderEnv env, PerformanceGuard guard) {
        for (HudElement element : sortedByZ()) {
            if (!element.isEnabled()) {
                guard.noteDisabled();
                continue;
            }
            env.setScaleFactor((float) (element.scale() * guard.screenScale(env.screenHeight())
                    * guard.hudScaleMultiplier()));
            if (!guard.shouldDraw(element, env.screenWidth(), env.screenHeight())) {
                continue; // culled or budget exhausted (counted by the guard)
            }
            try {
                element.renderElement(ctx, env);
                guard.noteDrawn();
            } catch (RuntimeException e) {
                // A broken element must never take the whole HUD down.
                guard.noteElementError(element.id());
            }
        }
    }

    // ------------------------------------------------------------ persistence

    /** All element layouts (and their extra data). */
    public Map<String, Object> toJson() {
        Map<String, Object> map = new LinkedHashMap<>();
        for (HudElement element : elements.values()) {
            map.put(element.id(), element.layoutToJson());
        }
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("elements", map);
        return root;
    }

    public void fromJson(Map<String, Object> root) {
        if (root == null) {
            return;
        }
        Map<String, Object> elementMap = Json.getMap(root, "elements");
        for (Map.Entry<String, Object> entry : elementMap.entrySet()) {
            HudElement element = elements.get(entry.getKey());
            if (element != null && entry.getValue() instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> layout = (Map<String, Object>) entry.getValue();
                element.layoutFromJson(layout);
            }
        }
    }
}

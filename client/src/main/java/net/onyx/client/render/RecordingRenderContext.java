package net.onyx.client.render;

import java.util.ArrayList;
import java.util.List;

/**
 * A {@link RenderContext} that records every draw call into an ordered list
 * of {@link DrawOp}s instead of drawing anywhere.
 *
 * <p>This is the backbone of the client self-test and of the HUD editor
 * live preview: assertions inspect the recorded operations, and the editor
 * shows a faithful preview of what would be drawn. It never touches real
 * graphics.
 */
public final class RecordingRenderContext implements RenderContext {

    /** Kind of a recorded draw operation. */
    public enum OpType {
        FILL_RECT, OUTLINE_RECT, GRADIENT_RECT, DRAW_TEXT, TEXT_WIDTH,
        ICON_PLACEHOLDER, PUSH_CLIP, POP_CLIP, SET_OPACITY, ITEM_STACK
    }

    /** One recorded draw call with all its arguments. */
    public static final class DrawOp {
        public final OpType type;
        public final float x;
        public final float y;
        public final float width;
        public final float height;
        public final String text;
        public final int argb;
        public final int argb2;
        public final FontSpec font;
        public final float opacity;
        public final int sequence;

        DrawOp(OpType type, float x, float y, float width, float height,
               String text, int argb, int argb2, FontSpec font, float opacity, int sequence) {
            this.type = type;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.text = text;
            this.argb = argb;
            this.argb2 = argb2;
            this.font = font;
            this.opacity = opacity;
            this.sequence = sequence;
        }

        @Override
        public String toString() {
            return "#" + sequence + " " + type + " x=" + x + " y=" + y
                    + " w=" + width + " h=" + height
                    + (text != null ? " text=" + text : "")
                    + " argb=" + Integer.toHexString(argb);
        }
    }

    private final float screenWidth;
    private final float screenHeight;

    private final List<DrawOp> ops = new ArrayList<>();
    private int sequence;
    private float opacity = 1.0f;
    private int clipDepth;

    public RecordingRenderContext(float screenWidth, float screenHeight) {
        if (screenWidth <= 0 || screenHeight <= 0) {
            throw new IllegalArgumentException("screen dimensions must be positive");
        }
        this.screenWidth = screenWidth;
        this.screenHeight = screenHeight;
    }

    @Override
    public void fillRect(float x, float y, float width, float height, int argb) {
        ops.add(new DrawOp(OpType.FILL_RECT, x, y, width, height, null, argb, 0, null, opacity, sequence++));
    }

    @Override
    public void outlineRect(float x, float y, float width, float height, int argb, float lineThickness) {
        ops.add(new DrawOp(OpType.OUTLINE_RECT, x, y, width, height, null, argb, Float.floatToIntBits(lineThickness),
                null, opacity, sequence++));
    }

    @Override
    public void gradientRect(float x, float y, float width, float height, int argbTop, int argbBottom) {
        ops.add(new DrawOp(OpType.GRADIENT_RECT, x, y, width, height, null, argbTop, argbBottom, null, opacity,
                sequence++));
    }

    @Override
    public void drawText(float x, float y, String text, int argb, FontSpec font) {
        ops.add(new DrawOp(OpType.DRAW_TEXT, x, y, textWidth(text, font), 0, text, argb, 0,
                font == null ? FontSpec.DEFAULT : font, opacity, sequence++));
    }

    @Override
    public float textWidth(String text, FontSpec font) {
        float width = (font == null ? FontSpec.DEFAULT : font).measure(text);
        ops.add(new DrawOp(OpType.TEXT_WIDTH, 0, 0, width, 0, text, 0, 0,
                font == null ? FontSpec.DEFAULT : font, opacity, sequence++));
        return width;
    }

    @Override
    public void drawIconPlaceholder(float x, float y, float size, String label, int argb) {
        ops.add(new DrawOp(OpType.ICON_PLACEHOLDER, x, y, size, size, label, argb, 0, null, opacity, sequence++));
    }

    @Override
    public void pushClip(float x, float y, float width, float height) {
        clipDepth++;
        ops.add(new DrawOp(OpType.PUSH_CLIP, x, y, width, height, null, 0, 0, null, opacity, sequence++));
    }

    @Override
    public void popClip() {
        clipDepth--;
        ops.add(new DrawOp(OpType.POP_CLIP, 0, 0, 0, 0, null, 0, 0, null, opacity, sequence++));
    }

    @Override
    public void setOpacity(float opacity) {
        this.opacity = opacity;
        ops.add(new DrawOp(OpType.SET_OPACITY, 0, 0, 0, 0, null, Float.floatToIntBits(opacity), 0, null, opacity,
                sequence++));
    }

    @Override
    public float getScreenWidth() {
        return screenWidth;
    }

    @Override
    public float getScreenHeight() {
        return screenHeight;
    }

    @Override
    public void drawItemStackPlaceholder(float x, float y, float size, String itemLabel) {
        ops.add(new DrawOp(OpType.ITEM_STACK, x, y, size, size, itemLabel, 0, 0, null, opacity, sequence++));
    }

    // ------------------------------------------------------------- inspection

    /** All recorded operations in call order. */
    public List<DrawOp> ops() {
        return new ArrayList<>(ops);
    }

    /** Number of recorded operations of one kind. */
    public int count(OpType type) {
        int count = 0;
        for (DrawOp op : ops) {
            if (op.type == type) {
                count++;
            }
        }
        return count;
    }

    /** Whether a DRAW_TEXT op with a text containing {@code fragment} was recorded. */
    public boolean hasText(String fragment) {
        return firstIndexOfText(fragment) >= 0;
    }

    /** Index of the first DRAW_TEXT op containing the fragment, or -1. */
    public int firstIndexOfText(String fragment) {
        for (int i = 0; i < ops.size(); i++) {
            DrawOp op = ops.get(i);
            if (op.type == OpType.DRAW_TEXT && op.text != null && op.text.contains(fragment)) {
                return i;
            }
        }
        return -1;
    }

    /** Texts of all DRAW_TEXT operations in order. */
    public List<String> texts() {
        List<String> result = new ArrayList<>();
        for (DrawOp op : ops) {
            if (op.type == OpType.DRAW_TEXT) {
                result.add(op.text);
            }
        }
        return result;
    }

    /** The last recorded op, or {@code null} when nothing was drawn. */
    public DrawOp lastOp() {
        return ops.isEmpty() ? null : ops.get(ops.size() - 1);
    }

    /** Current clip nesting depth (for balance assertions). */
    public int clipDepth() {
        return clipDepth;
    }

    /** Current opacity multiplier. */
    public float currentOpacity() {
        return opacity;
    }

    /** Clears all recorded operations (keeps screen size). */
    public void clear() {
        ops.clear();
        sequence = 0;
        opacity = 1.0f;
        clipDepth = 0;
    }
}

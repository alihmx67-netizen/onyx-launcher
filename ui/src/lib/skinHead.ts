/**
 * Minecraft head renderer (canvas 2D, no libraries).
 *
 * A skin is a 64×64 texture. The head occupies a 8×8 cube at (0,0)-(32,16) and the
 * "hat" overlay sits 32 px to its right. Every visible face is drawn as an affine
 * transformed 8×8 slice (nearest-neighbour sampling ⇒ crisp pixels), so the head
 * looks like a real 3D cube that can turn around its vertical axis.
 *
 * No pixel is ever read back from the canvas, so a cross-origin skin that lacks CORS
 * headers still renders (the canvas is merely "tainted", which is harmless here).
 */

type V3 = [number, number, number];

interface FaceDef {
  /** top-left corner of the face in cube space (cube spans -0.5..0.5). */
  o: V3;
  /** texture → right direction. */
  u: V3;
  /** texture → down direction. */
  v: V3;
  /** 8×8 region of the skin texture. */
  tex: [number, number];
  /** 0 = none, > 0 darken, < 0 lighten. */
  shade: number;
}

const BASE_FACES: FaceDef[] = [
  { o: [-0.5, -0.5, 0.5], u: [1, 0, 0], v: [0, 1, 0], tex: [8, 8], shade: 0 }, // front
  { o: [0.5, -0.5, 0.5], u: [0, 0, -1], v: [0, 1, 0], tex: [16, 8], shade: 0.2 }, // character's left
  { o: [-0.5, -0.5, -0.5], u: [0, 0, 1], v: [0, 1, 0], tex: [0, 8], shade: 0.3 }, // character's right
  { o: [0.5, -0.5, -0.5], u: [-1, 0, 0], v: [0, 1, 0], tex: [24, 8], shade: 0.24 }, // back
  { o: [-0.5, -0.5, -0.5], u: [1, 0, 0], v: [0, 0, 1], tex: [8, 0], shade: -0.07 }, // top
];

/** Hat overlay: same geometry, texture shifted 32 px to the right. */
const HAT_FACES: FaceDef[] = BASE_FACES.map((f) => ({ ...f, tex: [f.tex[0] + 32, f.tex[1]], shade: 0 }));

const LAYERS: FaceDef[][] = [BASE_FACES, HAT_FACES];
/** Hat layer inflation (9 px over an 8 px face). */
const HAT_INFLATE = 1.125;
/** Slight overlap so anti-aliased edges never leave seams between faces. */
const EPS = 0.012;
/** Default ¾ view (front + left side). */
export const DEFAULT_HEAD_ANGLE = 0.56;
const PITCH = 0.46;

export type HeadLayers = HTMLCanvasElement[][];

function cross(a: V3, b: V3): V3 {
  return [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]];
}

function slice(source: CanvasImageSource, sx: number, sy: number, w: number, h: number): HTMLCanvasElement {
  const c = document.createElement("canvas");
  c.width = w;
  c.height = h;
  const x = c.getContext("2d");
  if (x) {
    x.imageSmoothingEnabled = false;
    try {
      x.drawImage(source, sx, sy, w, h, 0, 0, w, h);
    } catch {
      /* source not drawable — leave transparent */
    }
  }
  return c;
}

/** Cut the 5 needed 8×8 slices for the base and the hat layer out of a skin. */
export function sliceHead(skin: CanvasImageSource): HeadLayers {
  return LAYERS.map((faces) => faces.map((f) => slice(skin, f.tex[0], f.tex[1], 8, 8)));
}

function mulberry32(seed: number): () => number {
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

function jitter(hex: string, rnd: () => number, amount: number): string {
  const n = parseInt(hex.slice(1), 16);
  const d = Math.round((rnd() - 0.5) * 2 * amount * 255);
  const ch = (shift: number) => Math.max(0, Math.min(255, ((n >> shift) & 255) + d));
  return `rgb(${ch(16)},${ch(8)},${ch(0)})`;
}

let defaultSkinCache: HTMLCanvasElement | null = null;

/**
 * Procedural "Steve-like" default head (hair, eyes, nose, mouth) painted pixel by
 * pixel. Used whenever a skin cannot be loaded — no external image is required.
 */
export function getDefaultSkin(): HTMLCanvasElement {
  if (defaultSkinCache) return defaultSkinCache;
  const c = document.createElement("canvas");
  c.width = 64;
  c.height = 64;
  const x = c.getContext("2d");
  if (x) {
    const rnd = mulberry32(1337);
    const put = (px: number, py: number, base: string, amount = 10) => {
      x.fillStyle = jitter(base, rnd, amount);
      x.fillRect(px, py, 1, 1);
    };
    const HAIR = "#3a2a20";
    const SKIN = "#c9976b";
    for (let iy = 0; iy < 8; iy++) {
      for (let ix = 0; ix < 8; ix++) {
        put(8 + ix, iy, HAIR, 14); // top
        // front: hair fringe on the two first rows
        const hairFront = iy < 2 || (iy === 2 && (ix === 0 || ix === 7));
        put(8 + ix, 8 + iy, hairFront ? HAIR : SKIN, hairFront ? 14 : 7);
        // right / left sides: hair on top, sideburn at the front edge
        put(ix, 8 + iy, iy < 3 || (iy === 3 && ix === 7) ? HAIR : SKIN, iy < 3 ? 14 : 7);
        put(16 + ix, 8 + iy, iy < 3 || (iy === 3 && ix === 0) ? HAIR : SKIN, iy < 3 ? 14 : 7);
        // back: hair down to the neck
        put(24 + ix, 8 + iy, iy < 5 ? HAIR : SKIN, iy < 5 ? 14 : 7);
      }
    }
    const flat = (px: number, py: number, color: string) => {
      x.fillStyle = color;
      x.fillRect(px, py, 1, 1);
    };
    // eyes (row 4 of the face): white + iris, iris + white
    flat(9, 12, "#ffffff");
    flat(10, 12, "#4a63b8");
    flat(13, 12, "#4a63b8");
    flat(14, 12, "#ffffff");
    // nose
    for (let ix = 10; ix <= 13; ix++) flat(ix, 13, "#a9744c");
    // mouth
    for (let ix = 10; ix <= 13; ix++) flat(ix, 14, "#7a4a35");
    flat(9, 14, "#b9845a");
    flat(14, 14, "#b9845a");
  }
  defaultSkinCache = c;
  return c;
}

let defaultLayersCache: HeadLayers | null = null;

export function defaultHeadLayers(): HeadLayers {
  if (!defaultLayersCache) defaultLayersCache = sliceHead(getDefaultSkin());
  return defaultLayersCache;
}

/**
 * Draws the head on `canvas`.
 * @param theta rotation around the vertical axis (radians)
 */
export function drawHead(ctx: CanvasRenderingContext2D, canvas: HTMLCanvasElement, layers: HeadLayers, theta: number): void {
  const px = canvas.width;
  const h = px * 0.6; // cube edge length in device px
  const cx = px / 2;
  const cy = px / 2;
  const c = Math.cos(theta);
  const s = Math.sin(theta);
  const cp = Math.cos(PITCH);
  const sp = Math.sin(PITCH);

  ctx.setTransform(1, 0, 0, 1, 0, 0);
  ctx.clearRect(0, 0, px, px);
  ctx.imageSmoothingEnabled = false;

  const project = (p: V3): V3 => {
    const X = p[0] * c - p[2] * s;
    const Z = p[0] * s + p[2] * c;
    return [cx + X * h, cy + (p[1] * cp + Z * sp) * h, -p[1] * sp + Z * cp];
  };

  const visible = BASE_FACES.map((f) => {
    const n = cross(f.u, f.v);
    return -n[1] * sp + (n[0] * s + n[2] * c) * cp > 0;
  });

  const faceTransform = (f: FaceDef, k: number): void => {
    const off = -(k - 1) / 2;
    const o: V3 = [
      f.o[0] * k + off * (f.u[0] + f.v[0]),
      f.o[1] * k + off * (f.u[1] + f.v[1]),
      f.o[2] * k + off * (f.u[2] + f.v[2]),
    ];
    const a: V3 = [o[0] + f.u[0] * k, o[1] + f.u[1] * k, o[2] + f.u[2] * k];
    const b: V3 = [o[0] + f.v[0] * k, o[1] + f.v[1] * k, o[2] + f.v[2] * k];
    const O = project(o);
    const A = project(a);
    const B = project(b);
    ctx.setTransform(A[0] - O[0], A[1] - O[1], B[0] - O[0], B[1] - O[1], O[0], O[1]);
  };

  // 1) base head, 2) hat overlay
  for (let L = 0; L < LAYERS.length; L++) {
    const k = L === 0 ? 1 : HAT_INFLATE;
    BASE_FACES.forEach((f, i) => {
      if (!visible[i]) return;
      const img = layers[L]?.[i];
      if (!img) return;
      faceTransform(f, k);
      ctx.drawImage(img, -EPS, -EPS, 1 + 2 * EPS, 1 + 2 * EPS);
    });
  }

  // 3) shading: top a touch lighter, sides darker (once, over both layers)
  BASE_FACES.forEach((f, i) => {
    if (!visible[i] || f.shade === 0) return;
    faceTransform(f, 1);
    ctx.fillStyle = f.shade > 0 ? `rgba(0,0,0,${f.shade})` : `rgba(255,255,255,${-f.shade})`;
    ctx.fillRect(-EPS, -EPS, 1 + 2 * EPS, 1 + 2 * EPS);
  });

  ctx.setTransform(1, 0, 0, 1, 0, 0);
}

/**
 * Loads a skin texture. Tries `crossOrigin="anonymous"` first (Mojang's texture CDN
 * supports it); if that is refused the image is loaded without CORS — drawing still
 * works, only pixel read-back would be blocked (and it is never used).
 */
export function loadSkin(url: string): Promise<HTMLImageElement> {
  return new Promise((resolve, reject) => {
    const attempt = (cors: boolean) => {
      const img = new Image();
      if (cors) img.crossOrigin = "anonymous";
      img.onload = () => resolve(img);
      img.onerror = () => {
        img.onload = null;
        img.onerror = null;
        if (cors) attempt(false);
        else reject(new Error("skin load failed"));
      };
      img.src = url;
    };
    attempt(true);
  });
}

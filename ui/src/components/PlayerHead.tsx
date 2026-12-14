import { useEffect, useRef, useState } from "react";
import { defaultHeadLayers, DEFAULT_HEAD_ANGLE, drawHead, loadSkin, sliceHead, type HeadLayers } from "../lib/skinHead";

/**
 * Rotating 3D Minecraft head (canvas). Shows the account's real skin when a URL
 * is given; otherwise the procedural default head — so the player is never a
 * blank square.
 */
export function PlayerHead({ url, size = 96, spin = true }: { url?: string | null; size?: number; spin?: boolean }) {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const [layers, setLayers] = useState<HeadLayers | null>(null);
  const raf = useRef<number | null>(null);

  useEffect(() => {
    let cancelled = false;
    setLayers(null);
    if (!url) {
      setLayers(defaultHeadLayers());
      return;
    }
    loadSkin(url)
      .then((img) => {
        if (!cancelled) setLayers(sliceHead(img));
      })
      .catch(() => {
        if (!cancelled) setLayers(defaultHeadLayers());
      });
    return () => {
      cancelled = true;
    };
  }, [url]);

  useEffect(() => {
    const canvas = canvasRef.current;
    const ctx = canvas?.getContext("2d");
    if (!canvas || !ctx || !layers) return;
    const dpr = Math.min(2, window.devicePixelRatio || 1);
    canvas.width = size * dpr;
    canvas.height = size * dpr;
    let theta = DEFAULT_HEAD_ANGLE;
    const frame = () => {
      drawHead(ctx, canvas, layers, theta);
    };
    frame();
    if (!spin) return;
    let last = performance.now();
    const tick = (now: number) => {
      // slow idle turn; pauses completely while the window is hidden
      if (!document.hidden) {
        theta += Math.min(0.05, ((now - last) / 1000) * 0.55);
        frame();
      }
      last = now;
      raf.current = window.requestAnimationFrame(tick);
    };
    raf.current = window.requestAnimationFrame(tick);
    return () => {
      if (raf.current != null) window.cancelAnimationFrame(raf.current);
    };
  }, [layers, size, spin]);

  return <canvas ref={canvasRef} className="player-head" style={{ width: size, height: size }} aria-hidden />;
}

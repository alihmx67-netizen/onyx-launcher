import { useEffect, useState, type CSSProperties } from "react";

/**
 * Renders a Minecraft skin (64x64 texture) using CSS background cropping:
 * face with hat layer, torso, arms and legs. Pure CSS — no external libs.
 */
export function SkinPreview({ url, s = 5 }: { url: string; s?: number }) {
  const [state, setState] = useState<"loading" | "ok" | "fail">("loading");

  useEffect(() => {
    setState("loading");
    const img = new Image();
    img.onload = () => setState("ok");
    img.onerror = () => setState("fail");
    img.src = url;
    return () => {
      img.onload = null;
      img.onerror = null;
    };
  }, [url]);

  if (state === "fail") {
    return (
      <div className="skin-fallback" style={{ width: 10 * s, height: 10 * s }}>
        ?
      </div>
    );
  }
  if (state === "loading") {
    return <div className="skin-skeleton" style={{ width: 10 * s, height: 10 * s }} />;
  }

  const texStyle = (x: number, y: number, w: number, h: number): CSSProperties => ({
    width: w * s,
    height: h * s,
    backgroundImage: `url("${url}")`,
    backgroundSize: `${64 * s}px ${64 * s}px`,
    backgroundPosition: `${-x * s}px ${-y * s}px`,
    imageRendering: "pixelated",
  });

  return (
    <div className="skin-preview" style={{ gap: s }}>
      <div style={texStyle(44, 20, 4, 12)} />
      <div className="skin-center">
        <div className="skin-head-wrap">
          <div style={texStyle(8, 8, 8, 8)} />
          <div style={{ ...texStyle(40, 8, 8, 8), position: "absolute", top: 0 }} />
        </div>
        <div style={texStyle(20, 20, 8, 12)} />
        <div className="skin-legs">
          <div style={texStyle(4, 20, 4, 12)} />
          <div style={texStyle(4, 20, 4, 12)} />
        </div>
      </div>
      <div style={texStyle(44, 20, 4, 12)} />
    </div>
  );
}

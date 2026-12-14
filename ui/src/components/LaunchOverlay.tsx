import { useEffect, useRef, useState } from "react";
import { Button, ProgressBar } from "./ui";
import { useT } from "../i18n";
import type { DictKey } from "../i18n";
import { downloadActive, useGame } from "../store/game";

const TIPS: DictKey[] = [
  "launch.tip_overlay",
  "launch.tip_clickgui",
  "launch.tip_mods",
  "launch.tip_diagnostics",
];

/** Full-screen launch experience: rotating 3D onyx gem, real status + progress. */
export function LaunchOverlay() {
  const t = useT();
  const g = useGame();
  const [tip, setTip] = useState(0);
  const [downloading, setDownloading] = useState(false);
  const raf = useRef<number | null>(null);
  const cubeRef = useRef<HTMLDivElement | null>(null);

  // rotate the gem with rAF only while the overlay is visible (no idle CPU burn)
  useEffect(() => {
    if (!g.shown) return;
    let start = performance.now();
    const tick = (now: number) => {
      const el = cubeRef.current;
      if (el) {
        const deg = (now - start) / 14;
        el.style.transform = `rotateX(-22deg) rotateY(${deg}deg)`;
      }
      raf.current = window.requestAnimationFrame(tick);
    };
    raf.current = window.requestAnimationFrame(tick);
    return () => {
      if (raf.current != null) window.cancelAnimationFrame(raf.current);
    };
  }, [g.shown]);

  useEffect(() => {
    if (!g.shown) return;
    const id = window.setInterval(() => setTip((i) => (i + 1) % TIPS.length), 4000);
    const dl = window.setInterval(() => setDownloading(downloadActive()), 500);
    return () => {
      window.clearInterval(id);
      window.clearInterval(dl);
    };
  }, [g.shown]);

  if (!g.shown) return null;

  const busy = g.phase === "preparing" || g.phase === "starting" || g.phase === "cancelling";
  const failed = g.phase === "failed";

  return (
    <div className={`launch-overlay ${g.closing ? "closing" : ""}`} role="dialog" aria-label={t("launch.title")}>
      <div className="launch-glow" aria-hidden />
      <div className="cube-stage" aria-hidden>
        <div className="cube" ref={cubeRef}>
          <div className="cube-face f-front" />
          <div className="cube-face f-back" />
          <div className="cube-face f-right" />
          <div className="cube-face f-left" />
          <div className="cube-face f-top" />
          <div className="cube-face f-bottom" />
        </div>
      </div>

      <h2 className="launch-name">{g.instanceName}</h2>
      <p className="launch-status" aria-live="polite">
        {t(g.statusKey)}
        {g.detail && !failed ? <span className="muted"> · {g.detail}</span> : null}
      </p>

      {failed && g.error && <p className="launch-error">{g.error}</p>}

      {busy && (
        <div className="launch-progress">
          {g.progress != null || downloading ? (
            <ProgressBar value={g.progress} label={g.progress != null ? `${Math.round(g.progress)}%` : undefined} />
          ) : (
            <div className="indeterminate" />
          )}
        </div>
      )}

      {busy && <p className="launch-tip">{t(TIPS[tip])}</p>}

      <div className="launch-actions">
        {(g.phase === "preparing" || g.phase === "starting") && (
          <Button variant="ghost" onClick={() => void g.cancel()}>
            {t("common.cancel")}
          </Button>
        )}
        {(failed || g.phase === "cancelled") && <Button onClick={g.dismiss}>{t("common.close")}</Button>}
      </div>
    </div>
  );
}

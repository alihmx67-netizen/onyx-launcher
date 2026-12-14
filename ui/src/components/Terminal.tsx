import { useEffect, useRef } from "react";
import { useT } from "../i18n";

export interface TermLine {
  text: string;
  kind?: "err" | "warn" | "ok" | "dim";
}

function classify(line: string): TermLine["kind"] {
  if (/\b(FATAL|SEVERE|ERROR|Exception|EXCEPTION|CRASH|crash report|Failed to )\b/i.test(line)) return "err";
  if (/\b(WARN|WARNING)\b/i.test(line)) return "warn";
  if (/started|listening|done|success/i.test(line) && line.length < 160) return "ok";
  if (/^\s*(DEBUG|TRACE)\b/i.test(line)) return "dim";
  return undefined;
}

/** Black terminal box with purple-tinted colors; always LTR. */
export function Terminal({ lines, height }: { lines: string[]; height?: number }) {
  const t = useT();
  const boxRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const el = boxRef.current;
    if (el) el.scrollTop = el.scrollHeight;
  }, [lines.length]);

  return (
    <div ref={boxRef} className="terminal" dir="ltr" style={height ? { height } : undefined}>
      {lines.length === 0 ? (
        <div className="terminal-empty">{t("play.log_empty")}</div>
      ) : (
        lines.map((line, i) => (
          <div key={i} className={`ln ${classify(line) ?? ""}`}>
            {line}
          </div>
        ))
      )}
    </div>
  );
}

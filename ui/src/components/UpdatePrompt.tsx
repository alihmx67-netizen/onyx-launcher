import { useCallback, useEffect, useRef, useState } from "react";
import { Badge, Button, Modal, Note } from "./ui";
import { DownloadIcon } from "./icons";
import { useT } from "../i18n";
import { api, isTauri } from "../lib/api";
import { errMsg, useTauriEvent } from "../lib/hooks";
import type { UpdateInfo, UpdateProgress } from "../lib/types";
import { formatBytes } from "../lib/utils";
import { useSettings } from "../store/settings";

type Phase = "idle" | "downloading" | "installing";

/**
 * Center-screen update prompt.
 *
 * The startup check is silent unless a signed feed is configured and announces
 * a newer build. "Later" remembers the skipped version; the next release will
 * prompt again. The Settings page can request a manual check and announces an
 * available build through the `onyx:update-available` DOM event.
 */
export function UpdatePrompt() {
  const t = useT();
  const lang = useSettings((s) => s.lang);
  const [info, setInfo] = useState<UpdateInfo | null>(null);
  const [open, setOpen] = useState(false);
  const [phase, setPhase] = useState<Phase>("idle");
  const [progress, setProgress] = useState<UpdateProgress | null>(null);
  const [error, setError] = useState<string | null>(null);
  const installedRef = useRef(false);

  const show = useCallback((next: UpdateInfo) => {
    setInfo(next);
    setError(null);
    setPhase("idle");
    setProgress(null);
    setOpen(true);
  }, []);

  useEffect(() => {
    if (!isTauri()) return;
    let alive = true;
    const timer = window.setTimeout(() => {
      api
        .updateCheck()
        .then((result) => {
          if (!alive || !result.configured || !result.available || !result.version) return;
          try {
            if (localStorage.getItem(`onyx.update.skip.${result.version}`)) return;
          } catch {
            /* storage may be unavailable; still show the prompt */
          }
          show(result);
        })
        .catch(() => {
          /* update checks must never break startup */
        });
    }, 1600);
    return () => {
      alive = false;
      window.clearTimeout(timer);
    };
  }, [show]);

  useEffect(() => {
    const handler = (event: Event) => {
      const detail = (event as CustomEvent<UpdateInfo>).detail;
      if (detail?.available && detail.version) show(detail);
    };
    window.addEventListener("onyx:update-available", handler);
    return () => window.removeEventListener("onyx:update-available", handler);
  }, [show]);

  useTauriEvent<UpdateProgress>("update-progress", (p) => {
    setPhase("downloading");
    setProgress(p);
  });

  useTauriEvent("update-installed", () => {
    installedRef.current = true;
    setPhase("installing");
  });

  const dismiss = () => {
    if (phase !== "idle") return;
    if (info?.version) {
      try {
        localStorage.setItem(`onyx.update.skip.${info.version}`, "1");
      } catch {
        /* ignore */
      }
    }
    setOpen(false);
  };

  const install = async () => {
    setError(null);
    setProgress(null);
    setPhase("downloading");
    try {
      await api.updateInstall();
      if (!installedRef.current) setPhase("installing");
    } catch (e) {
      if (installedRef.current) return;
      setError(errMsg(e));
      setPhase("idle");
    }
  };

  if (!info?.version) return null;

  const total = progress?.total ?? null;
  const percent = total && total > 0 ? Math.min(100, Math.round(((progress?.downloaded ?? 0) / total) * 100)) : null;
  const busy = phase !== "idle";
  const releaseDate =
    info.date == null
      ? null
      : new Date(info.date * 1000).toLocaleDateString(lang === "ar" ? "ar" : "en", {
          year: "numeric",
          month: "short",
          day: "numeric",
        });

  return (
    <Modal
      open={open}
      onClose={dismiss}
      title={t("update.title")}
      subtitle={t("update.subtitle", {
        v: info.version,
        current: info.current_version,
      })}
      width={600}
    >
      <div className="col" style={{ gap: 14 }}>
        <div className="row" style={{ gap: 8, alignItems: "center" }}>
          <Badge tone="accent">v{info.version}</Badge>
          <Badge tone="muted">{info.current_version}</Badge>
          {releaseDate && (
            <span className="muted" style={{ fontSize: 12 }}>
              {releaseDate}
            </span>
          )}
        </div>

        {info.notes && (
          <div className="col" style={{ gap: 5 }}>
            <strong style={{ fontSize: 13 }}>{t("update.notes")}</strong>
            <div
              className="muted"
              style={{ fontSize: 12.5, whiteSpace: "pre-wrap", maxHeight: 190, overflowY: "auto" }}
            >
              {info.notes}
            </div>
          </div>
        )}

        {phase === "downloading" && (
          <div className="col" style={{ gap: 6 }}>
            <div className={`progress${percent == null ? " indeterminate" : ""}`}>
              <i style={percent == null ? undefined : { width: `${percent}%` }} />
              {percent != null && <span className="progress-label">{percent}%</span>}
            </div>
            <span className="muted" style={{ fontSize: 12 }}>
              {t("update.downloading")}{" "}
              {progress
                ? `— ${formatBytes(progress.downloaded, lang)}${total ? ` / ${formatBytes(total, lang)}` : ""}`
                : ""}
            </span>
          </div>
        )}

        {phase === "installing" && <Note tone="ok">{t("update.installing")}</Note>}
        {error && <Note tone="danger">{`${t("update.failed")}: ${error}`}</Note>}

        <Note tone="info">{t("update.hint")}</Note>

        <div className="row" style={{ justifyContent: "flex-end", gap: 8 }}>
          <Button onClick={dismiss} disabled={busy}>
            {t("update.later")}
          </Button>
          <Button
            variant="primary"
            onClick={() => void install()}
            busy={phase === "downloading"}
            disabled={phase === "installing"}
            icon={<DownloadIcon size={15} />}
          >
            {phase === "downloading" ? t("update.preparing") : error ? t("update.retry") : t("update.now")}
          </Button>
        </div>
      </div>
    </Modal>
  );
}

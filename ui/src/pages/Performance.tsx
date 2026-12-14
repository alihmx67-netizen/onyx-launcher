import { useEffect, useState } from "react";
import { Badge, Button, Card, ErrorBox, Field, KV, Note, PageHeader, Select, Spinner } from "../components/ui";
import { CpuIcon, PerfIcon } from "../components/icons";
import { useT } from "../i18n";
import { api } from "../lib/api";
import { errMsg, useInvoke } from "../lib/hooks";
import type { PerfPreset } from "../lib/types";
import { formatMb, formatNumber } from "../lib/utils";
import { useSettings } from "../store/settings";

export default function Performance() {
  const t = useT();
  const lang = useSettings((s) => s.lang);
  const hw = useInvoke(() => api.performanceHardware(), []);
  const instances = useInvoke(() => api.instancesList(), []);
  const [modded, setModded] = useState(false);
  const presets = useInvoke(() => api.performancePresets(modded), [modded]);

  const [instanceId, setInstanceId] = useState("");
  const [mode, setMode] = useState("");
  const [busy, setBusy] = useState(false);
  const [applyError, setApplyError] = useState<string | null>(null);
  const [applied, setApplied] = useState<{ m: string; inst: string; ram: number } | null>(null);

  useEffect(() => {
    if (!instanceId && instances.data && instances.data.length > 0) setInstanceId(instances.data[0].id);
  }, [instances.data, instanceId]);

  useEffect(() => {
    const p = (presets.data ?? [])[0];
    if (p) setMode(p.mode);
  }, [presets.data]);

  const h = hw.data;
  const usedPct = h && h.ram_total_mb > 0 ? ((h.ram_total_mb - h.ram_available_mb) / h.ram_total_mb) * 100 : null;

  const apply = async () => {
    if (!instanceId || !mode) return;
    setBusy(true);
    setApplyError(null);
    setApplied(null);
    try {
      const updated = await api.performanceApply(instanceId, mode);
      const preset = (presets.data ?? []).find((p) => p.mode === mode);
      const name = lang === "ar" ? preset?.name_ar : preset?.name_en;
      setApplied({ m: name ?? mode, inst: updated?.name ?? instanceId, ram: updated?.ram_mb ?? 0 });
    } catch (e) {
      setApplyError(errMsg(e));
    } finally {
      setBusy(false);
    }
  };

  const presetName = (p: PerfPreset) => (lang === "ar" ? p.name_ar : p.name_en);

  return (
    <div className="page">
      <PageHeader title={t("nav.performance")} subtitle={t("sub.performance")} />

      {hw.error ? (
        <ErrorBox error={hw.error} onRetry={hw.reload} />
      ) : hw.loading ? (
        <div className="page-loading">
          <Spinner size={22} />
        </div>
      ) : h ? (
        <Card>
          <h3 style={{ display: "flex", gap: 8, alignItems: "center" }}>
            <CpuIcon size={18} /> {t("perf.hardware_title")}
          </h3>
          <div className="severity-cards">
            <div>
              <KV k={t("perf.cpu")} v={h.cpu_name} />
              <KV k={t("perf.cores")} v={formatNumber(h.cpu_cores, lang)} />
              <KV k={t("perf.threads")} v={formatNumber(h.cpu_threads, lang)} />
            </div>
            <div>
              <KV k={t("perf.ram_total")} v={formatMb(h.ram_total_mb, lang)} />
              <KV k={t("perf.ram_available")} v={formatMb(h.ram_available_mb, lang)} />
              <KV k={t("perf.ram_used")} v={h.ram_total_mb - h.ram_available_mb >= 0 ? formatMb(h.ram_total_mb - h.ram_available_mb, lang) : "—"} />
            </div>
            <div>
              <KV
                k={t("perf.gpu")}
                v={
                  (h.gpu_names ?? []).length > 0 ? (
                    <span className="col" style={{ gap: 2 }}>
                      {h.gpu_names.map((g) => (
                        <span key={g}>{g}</span>
                      ))}
                    </span>
                  ) : (
                    t("perf.gpu_empty")
                  )
                }
              />
              <KV k={t("common.os")} v={h.os_name} />
            </div>
          </div>
          {usedPct != null && (
            <div style={{ marginTop: 12 }}>
              <div className="progress" style={{ height: 14 }}>
                <i style={{ width: `${Math.min(100, Math.max(0, usedPct))}%` }} />
                <span className="progress-label">
                  {t("perf.ram_bar", { used: formatMb(h.ram_total_mb - h.ram_available_mb, lang), total: formatMb(h.ram_total_mb, lang) })}
                </span>
              </div>
            </div>
          )}
        </Card>
      ) : (
        <Note tone="warn">{t("perf.no_hardware")}</Note>
      )}

      <Card>
        <div className="row" style={{ justifyContent: "space-between" }}>
          <h3 style={{ display: "flex", gap: 8, alignItems: "center" }}>
            <PerfIcon size={18} /> {t("perf.presets_title")}
          </h3>
          <div className="row">
            <button className={`chip ${!modded ? "on" : ""}`} onClick={() => setModded(false)}>
              {t("perf.for_vanilla")}
            </button>
            <button className={`chip ${modded ? "on" : ""}`} onClick={() => setModded(true)}>
              {t("perf.for_modded")}
            </button>
          </div>
        </div>
        {presets.error ? (
          <ErrorBox error={presets.error} onRetry={presets.reload} />
        ) : presets.loading ? (
          <div className="page-loading">
            <Spinner size={18} />
          </div>
        ) : (presets.data ?? []).length === 0 ? (
          <Note tone="warn">{t("perf.no_presets")}</Note>
        ) : (
          <div className="grid" style={{ marginTop: 10 }}>
            {(presets.data ?? []).map((p) => (
              <Card key={p.mode} className="hover" onClick={() => setMode(p.mode)}>
                <div className="row" style={{ justifyContent: "space-between" }}>
                  <strong>{presetName(p)}</strong>
                  {mode === p.mode ? <Badge tone="primary">{t("common.active")}</Badge> : <Badge tone="muted">{p.mode}</Badge>}
                </div>
                <KV k={t("perf.rec_ram")} v={t("instances.ram_display", { n: p.recommended_ram_mb })} />
                <p className="muted" style={{ fontSize: 12 }}>
                  <strong>{t("perf.jvm_args")}:</strong>{" "}
                  <span className="code-inline">{Array.isArray(p.jvm_args) ? p.jvm_args.join(" ") : p.jvm_args}</span>
                </p>
                {p.notes && (
                  <p className="muted" style={{ fontSize: 12, margin: 0 }}>
                    <strong>{t("perf.notes_label")}:</strong> {p.notes}
                  </p>
                )}
              </Card>
            ))}
          </div>
        )}
      </Card>

      <Card>
        <h3>{t("perf.apply_to")}</h3>
        {instances.error ? (
          <ErrorBox error={instances.error} onRetry={instances.reload} />
        ) : (instances.data ?? []).length === 0 ? (
          <Note tone="warn">{t("instances.empty_title")}</Note>
        ) : (
          <div className="row" style={{ alignItems: "flex-end" }}>
            <Field label={t("perf.pick_instance")}>
              <Select
                value={instanceId}
                onChange={(e) => setInstanceId(e.target.value)}
                options={(instances.data ?? []).map((i) => ({
                  value: i.id,
                  label: `${i.name} — ${i.mc_version}`,
                }))}
                style={{ minWidth: 230 }}
              />
            </Field>
            <Field label={t("perf.mode_label")}>
              <Select
                value={mode}
                onChange={(e) => setMode(e.target.value)}
                options={(presets.data ?? []).map((p) => ({ value: p.mode, label: presetName(p) }))}
                style={{ minWidth: 180 }}
              />
            </Field>
            <div style={{ paddingBottom: 12 }}>
              <Button variant="primary" busy={busy} disabled={!instanceId || !mode} onClick={() => void apply()}>
                {t("perf.apply_btn")}
              </Button>
            </div>
          </div>
        )}
        {applyError && <ErrorBox error={applyError} onRetry={() => setApplyError(null)} />}
        {applied && <Note tone="ok">{t("perf.applied_note", { m: applied.m, inst: applied.inst, ram: applied.ram })}</Note>}
      </Card>
    </div>
  );
}

import { useEffect, useState } from "react";
import { Badge, Button, Card, ErrorBox, Field, Note, PageHeader, Select, Spinner } from "../components/ui";
import { DiagnosticsIcon, ShieldIcon } from "../components/icons";
import { useT } from "../i18n";
import { api } from "../lib/api";
import { errMsg, useInvoke } from "../lib/hooks";
import type { DiagnosticsResult } from "../lib/types";
import { useRouter } from "../router";

function severityBadge(t: ReturnType<typeof useT>, sev: string) {
  const s = (sev ?? "").toLowerCase();
  if (s.includes("low") || s.includes("منخفض")) return <Badge tone="ok">{t("diag.sev_low")}</Badge>;
  if (s.includes("medium") || s.includes("متوسط")) return <Badge tone="warn">{t("diag.sev_medium")}</Badge>;
  if (s.includes("high") || s.includes("عالي")) return <Badge tone="danger">{t("diag.sev_high")}</Badge>;
  if (s.includes("critical") || s.includes("حرج")) return <Badge tone="danger">{t("diag.sev_critical")}</Badge>;
  return <Badge tone="muted">{sev || "—"}</Badge>;
}

export default function Diagnostics() {
  const t = useT();
  const { params } = useRouter();
  const instances = useInvoke(() => api.instancesList(), []);
  const [instanceId, setInstanceId] = useState(params.instance ?? "");
  const [result, setResult] = useState<DiagnosticsResult | null>(null);
  const [nullResult, setNullResult] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [repairing, setRepairing] = useState(false);
  const [repaired, setRepaired] = useState<number | null>(null);
  const [repairError, setRepairError] = useState<string | null>(null);

  useEffect(() => {
    if (!instanceId && instances.data && instances.data.length > 0) setInstanceId(instances.data[0].id);
  }, [instances.data, instanceId]);

  const analyze = async () => {
    if (!instanceId) return;
    setBusy(true);
    setError(null);
    setResult(null);
    setNullResult(false);
    setRepaired(null);
    try {
      const r = await api.diagnosticsAnalyze(instanceId);
      if (r) setResult(r);
      else setNullResult(true);
    } catch (e) {
      setError(errMsg(e));
    } finally {
      setBusy(false);
    }
  };

  const repair = async () => {
    setRepairing(true);
    setRepairError(null);
    try {
      const r = await api.diagnosticsRepair(instanceId);
      setRepaired(r.fixed);
      void analyze();
    } catch (e) {
      setRepairError(errMsg(e));
    } finally {
      setRepairing(false);
    }
  };

  return (
    <div className="page">
      <PageHeader title={t("nav.diagnostics")} subtitle={t("sub.diagnostics")} />

      <Card>
        <Note tone="info">{t("diag.hint")}</Note>
        {instances.error ? (
          <ErrorBox error={instances.error} onRetry={instances.reload} />
        ) : (instances.data ?? []).length === 0 ? (
          <Note tone="warn">{t("instances.empty_title")}</Note>
        ) : (
          <div className="row" style={{ alignItems: "flex-end", marginTop: 8 }}>
            <Field label={t("diag.pick_instance")}>
              <Select
                value={instanceId}
                onChange={(e) => {
                  setInstanceId(e.target.value);
                  setResult(null);
                  setNullResult(false);
                }}
                options={(instances.data ?? []).map((i) => ({
                  value: i.id,
                  label: `${i.name} — ${i.mc_version}`,
                }))}
                style={{ minWidth: 250 }}
              />
            </Field>
            <div style={{ paddingBottom: 12 }}>
              <Button variant="primary" busy={busy} disabled={!instanceId} onClick={() => void analyze()}>
                {busy ? t("diag.analyzing") : t("diag.analyze_btn")}
              </Button>
            </div>
            <div style={{ paddingBottom: 12 }}>
              <Button
                variant="accent"
                busy={repairing}
                disabled={!instanceId}
                onClick={() => void repair()}
                icon={<ShieldIcon size={15} />}
              >
                {repairing ? t("diag.repairing") : t("diag.repair_btn")}
              </Button>
            </div>
          </div>
        )}
        {error && <ErrorBox error={error} onRetry={() => setError(null)} />}
        {repairError && <ErrorBox error={repairError} onRetry={() => setRepairError(null)} />}
        {repaired != null && <Note tone="ok">{t("diag.repaired_note", { n: repaired })}</Note>}
      </Card>

      {busy && (
        <div className="page-loading">
          <Spinner size={22} />
          <span>{t("diag.analyzing")}</span>
        </div>
      )}

      {!busy && nullResult && <Note tone="info">{t("diag.null_note")}</Note>}

      {!busy && result && (
        <Card>
          <div className="row" style={{ justifyContent: "space-between" }}>
            <h3 style={{ display: "flex", gap: 8, alignItems: "center" }}>
              <DiagnosticsIcon size={18} /> {t("diag.result_title")}
            </h3>
            <div className="row" style={{ gap: 8 }}>
              <span className="muted" style={{ fontSize: 12.5 }}>{t("diag.severity_label")}:</span>
              {severityBadge(t, result.severity)}
            </div>
          </div>
          <hr className="divider" />
          <div className="col" style={{ gap: 10 }}>
            <div>
              <strong>{t("diag.cause_label")}</strong>
              <p className="muted" style={{ margin: "2px 0 0" }}>{result.cause}</p>
            </div>
            <div>
              <strong>{t("common.description")}</strong>
              <p className="muted" style={{ margin: "2px 0 0" }}>{result.summary}</p>
            </div>
            <div className="row" style={{ gap: 8 }}>
              <span className="muted" style={{ fontSize: 12.5 }}>{t("diag.kind_label")}:</span>
              <Badge tone="accent">{result.detected_kind}</Badge>
            </div>
            {(result.culprits ?? []).length > 0 && (
              <div>
                <strong>{t("diag.culprits_label")}</strong>
                <div className="row" style={{ gap: 6, marginTop: 4 }}>
                  {result.culprits.map((c, i) => (
                    <span key={i} className="code-inline">{c}</span>
                  ))}
                </div>
              </div>
            )}
            {(result.suggestions ?? []).length > 0 && (
              <div>
                <strong>{t("diag.suggestions_label")}</strong>
                <ul className="suggestions muted">
                  {result.suggestions.map((s, i) => (
                    <li key={i}>{s}</li>
                  ))}
                </ul>
              </div>
            )}
          </div>
        </Card>
      )}

    </div>
  );
}
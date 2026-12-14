import { useState } from "react";
import { Button, Card, EmptyState, ErrorBox, Field, Note, PageHeader, Select, Spinner, TextInput } from "../components/ui";
import { ModpacksIcon } from "../components/icons";
import { useT } from "../i18n";
import { api } from "../lib/api";
import { errMsg, useInvoke } from "../lib/hooks";
import { useRouter } from "../router";

export default function Modpacks() {
  const t = useT();
  const { navigate } = useRouter();
  const instances = useInvoke(() => api.instancesList(), []);
  const [instanceId, setInstanceId] = useState("");
  const [path, setPath] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [result, setResult] = useState<{ files: number; inst: string } | null>(null);

  const target = (instances.data ?? []).find((i) => i.id === instanceId);

  const importPack = async () => {
    if (!target || !path.trim()) return;
    setBusy(true);
    setError(null);
    setResult(null);
    try {
      const r = await api.modrinthModpackInstall(target.id, path.trim());
      setResult({ files: r.files, inst: target.name });
    } catch (e) {
      setError(errMsg(e));
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="page">
      <PageHeader title={t("nav.modpacks")} subtitle={t("sub.modpacks")} />

      <Note tone="info">{t("modpacks.note")}</Note>
      <Note tone="warn">{t("modpacks.safety_note")}</Note>

      <Card>
        <h3>{t("modpacks.import_title")}</h3>
        {instances.error ? (
          <ErrorBox error={instances.error} onRetry={instances.reload} />
        ) : instances.loading ? (
          <div className="page-loading">
            <Spinner size={18} />
          </div>
        ) : (instances.data ?? []).length === 0 ? (
          <EmptyState icon={<ModpacksIcon size={30} />} title={t("instances.empty_title")}>
            {t("instances.empty_hint")}
          </EmptyState>
        ) : (
          <div className="row" style={{ alignItems: "flex-end" }}>
            <Field label={t("modpacks.target_instance")}>
              <Select
                value={instanceId}
                onChange={(e) => setInstanceId(e.target.value)}
                options={(instances.data ?? []).map((i) => ({
                  value: i.id,
                  label: `${i.name} — ${i.mc_version} (${i.loader})`,
                }))}
                style={{ minWidth: 240 }}
              />
            </Field>
            <Field label={t("modpacks.path_label")} hint={t("modpacks.path_hint")}>
              <TextInput value={path} onChange={(e) => setPath(e.target.value)} dir="ltr" placeholder="C:\\Downloads\\pack.mrpack" />
            </Field>
            <div style={{ paddingBottom: 12 }}>
              <Button variant="primary" busy={busy} disabled={!target || !path.trim()} onClick={() => void importPack()}>
                {busy ? t("common.installing") : t("modpacks.import_btn")}
              </Button>
            </div>
          </div>
        )}
        {(instances.data ?? []).length === 0 && !instances.loading && !instances.error && (
          <div className="row" style={{ marginTop: 10 }}>
            <Button onClick={() => navigate("/instances")}>{t("modpacks.create_cta")}</Button>
          </div>
        )}
        {error && <ErrorBox error={error} onRetry={() => setError(null)} />}
        {result && <Note tone="ok">{t("modpacks.result_note", { n: result.files, inst: result.inst })}</Note>}
      </Card>
    </div>
  );
}

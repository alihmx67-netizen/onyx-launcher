import { useState } from "react";
import { Button, Card, ErrorBox, Field, KV, Note, PageHeader, Select, TextInput } from "../components/ui";
import { CodeIcon } from "../components/icons";
import { useT } from "../i18n";
import { api } from "../lib/api";
import { useAction } from "../lib/hooks";

const TEMPLATES = ["basic", "empty", "items", "blocks", "gui", "entity", "performance", "client", "server", "multiplayer", "rendering", "networking"] as const;
// The ONYX SDK compiles Java (Kotlin projects scaffold Gradle-ready sources).
const LANGS = ["java", "kotlin"] as const;

export default function ModCreator() {
  const t = useT();

  const [modId, setModId] = useState("");
  const [template, setTemplate] = useState<string>("basic");
  const [langSel, setLangSel] = useState<string>("java");

  const initAct = useAction();
  const [createdPath, setCreatedPath] = useState("");

  const [dir, setDir] = useState("");
  const validateAct = useAction();
  const buildAct = useAction();
  const [validateRes, setValidateRes] = useState<{ ok: boolean; message: string } | null>(null);
  const [buildRes, setBuildRes] = useState<{ ok: boolean; message: string } | null>(null);

  const idValid = /^[a-z][a-z0-9_]*$/.test(modId.trim());

  const init = async () => {
    setValidateRes(null);
    setBuildRes(null);
    await initAct.run(
      () => api.sdkInit(modId.trim(), template, langSel),
      (r) => {
        setCreatedPath(r.path);
        setDir(r.path);
      },
    );
  };

  const validate = async () => {
    setValidateRes(null);
    await validateAct.run(() => api.sdkValidate(dir.trim()), (r) => setValidateRes(r));
  };

  const build = async () => {
    setBuildRes(null);
    await buildAct.run(() => api.sdkBuild(dir.trim()), (r) => setBuildRes(r));
  };

  return (
    <div className="page">
      <PageHeader title={t("nav.modcreator")} subtitle={t("sub.modcreator")} />

      <Card>
        <h3 style={{ display: "flex", gap: 8, alignItems: "center" }}>
          <CodeIcon size={17} /> {t("modcreator.init_title")}
        </h3>
        <div className="row" style={{ alignItems: "flex-end" }}>
          <Field label={t("modcreator.id_label")} hint={t("modcreator.id_hint")}>
            <TextInput value={modId} onChange={(e) => setModId(e.target.value)} dir="ltr" placeholder="my_first_mod" />
          </Field>
          <Field label={t("modcreator.template_label")}>
            <Select
              value={template}
              onChange={(e) => setTemplate(e.target.value)}
              options={TEMPLATES.map((tp) => ({
                value: tp,
                label: tp === "empty" ? t("modcreator.tpl_empty") : tp === "items" ? t("modcreator.tpl_item") : tp === "blocks" ? t("modcreator.tpl_block") : tp,
              }))}
            />
          </Field>
          <Field label={t("modcreator.lang_label")}>
            <Select value={langSel} onChange={(e) => setLangSel(e.target.value)} options={LANGS.map((l) => ({ value: l, label: l }))} />
          </Field>
          <div style={{ paddingBottom: 12 }}>
            <Button variant="primary" busy={initAct.busy} disabled={!idValid} onClick={() => void init()}>
              {t("modcreator.init_btn")}
            </Button>
          </div>
        </div>
        {!idValid && modId.length > 0 && <Note tone="warn">{t("modcreator.id_hint")}</Note>}
        {initAct.error && <ErrorBox error={initAct.error} onRetry={initAct.clearError} />}
        {createdPath && <Note tone="ok">{t("modcreator.created_note", { p: createdPath })}</Note>}
      </Card>

      <div className="grid">
        <Card>
          <h3>{t("modcreator.validate_title")}</h3>
          <Field label={t("modcreator.dir_label")}>
            <TextInput value={dir} onChange={(e) => setDir(e.target.value)} dir="ltr" />
          </Field>
          <Button busy={validateAct.busy} disabled={!dir.trim()} onClick={() => void validate()}>
            {t("modcreator.validate_btn")}
          </Button>
          {validateAct.error && <ErrorBox error={validateAct.error} onRetry={validateAct.clearError} />}
          {validateRes && (
            <Note tone={validateRes.ok ? "ok" : "danger"}>
              {validateRes.ok ? t("modcreator.result_ok", { m: validateRes.message }) : t("modcreator.result_fail", { m: validateRes.message })}
            </Note>
          )}
        </Card>
        <Card>
          <h3>{t("modcreator.build_title")}</h3>
          <Field label={t("modcreator.dir_label")}>
            <TextInput value={dir} onChange={(e) => setDir(e.target.value)} dir="ltr" />
          </Field>
          <Button variant="primary" busy={buildAct.busy} disabled={!dir.trim()} onClick={() => void build()}>
            {t("modcreator.build_btn")}
          </Button>
          {buildAct.error && <ErrorBox error={buildAct.error} onRetry={buildAct.clearError} />}
          {buildRes && (
            <Note tone={buildRes.ok ? "ok" : "danger"}>
              {buildRes.ok ? t("modcreator.result_ok", { m: buildRes.message }) : t("modcreator.result_fail", { m: buildRes.message })}
            </Note>
          )}
        </Card>
      </div>

      <Card>
        <h3>{t("modcreator.templates_title")}</h3>
        <div className="col" style={{ gap: 6 }}>
          <KV k="empty_mod" v={<span className="muted">{t("modcreator.tpl_empty")}</span>} />
          <KV k="basic_item" v={<span className="muted">{t("modcreator.tpl_item")}</span>} />
          <KV k="basic_block" v={<span className="muted">{t("modcreator.tpl_block")}</span>} />
        </div>
        <hr className="divider" />
        <h3>{t("modcreator.workflow_title")}</h3>
        <p className="muted" style={{ margin: 0 }}>{t("modcreator.workflow_body")}</p>
      </Card>
    </div>
  );
}

import { useEffect, useState } from "react";
import { Badge, Button, Card, CopyButton, ErrorBox, Field, Note, PageHeader, Select, TextInput, Toggle } from "../components/ui";
import { RefreshIcon } from "../components/icons";
import { useT } from "../i18n";
import { api, isTauri } from "../lib/api";
import { errMsg, useInvoke } from "../lib/hooks";
import { useSettings } from "../store/settings";
import { useToast } from "../store/toasts";

export default function Settings() {
  const t = useT();
  const s = useSettings();
  const info = useInvoke(() => (isTauri() ? api.appInfo() : Promise.resolve(null)), []);
  const toast = useToast();
  const [checking, setChecking] = useState(false);
  const [services, setServices] = useState({
    update_feed_url: "",
    mods_catalog_url: "",
    onyx_api_url: "",
    onyx_api_key: "",
  });
  const [savingServices, setSavingServices] = useState(false);

  useEffect(() => {
    if (!isTauri()) return;
    void api
      .settingsGet()
      .then((v) => {
        const str = (key: string) => (typeof v[key] === "string" ? (v[key] as string) : "");
        setServices({
          update_feed_url: str("update_feed_url"),
          mods_catalog_url: str("mods_catalog_url"),
          onyx_api_url: str("onyx_api_url") || "https://oanxe.com",
          onyx_api_key: str("onyx_api_key"),
        });
      })
      .catch(() => undefined);
  }, []);

  const saveServices = async () => {
    if (!isTauri() || savingServices) return;
    setSavingServices(true);
    try {
      await api.settingsSet({
        update_feed_url: services.update_feed_url.trim(),
        mods_catalog_url: services.mods_catalog_url.trim(),
        onyx_api_url: services.onyx_api_url.trim(),
        onyx_api_key: services.onyx_api_key.trim(),
      });
      toast("settings.services_saved", undefined, "ok");
    } catch (e) {
      toast("settings.services_failed", { err: errMsg(e) }, "danger");
    } finally {
      setSavingServices(false);
    }
  };

  const checkUpdates = async () => {
    if (!isTauri() || checking) return;
    setChecking(true);
    try {
      const result = await api.updateCheck();
      if (!result.configured) {
        toast("update.not_configured", undefined, "warn");
      } else if (result.available && result.version) {
        window.dispatchEvent(new CustomEvent("onyx:update-available", { detail: result }));
      } else {
        toast("update.up_to_date", undefined, "ok");
      }
    } catch (e) {
      toast("update.check_failed", { err: errMsg(e) }, "danger");
    } finally {
      setChecking(false);
    }
  };

  // ensure document reflects settings even if this is the only page visited
  useEffect(() => {
    document.documentElement.lang = s.lang;
  }, [s.lang]);

  return (
    <div className="page">
      <PageHeader title={t("nav.settings")} subtitle={t("sub.settings")} />
      <Note tone="info">{t("settings.saved_note")}</Note>

      <Card>
        <h3>{t("settings.language")}</h3>
        <Field label={t("settings.language")} hint={t("settings.language_desc")}>
          <Select
            value={s.lang}
            onChange={(e) => s.setLang(e.target.value === "ar" ? "ar" : "en")}
            options={[
              { value: "ar", label: "العربية (RTL)" },
              { value: "en", label: "English (LTR)" },
            ]}
            style={{ maxWidth: 260 }}
          />
        </Field>
      </Card>

      <Card>
        <h3>{t("settings.theme")}</h3>
        <div className="row" style={{ marginTop: 8 }}>
          <button className={`chip ${s.theme === "dark" ? "on" : ""}`} onClick={() => s.setTheme("dark")}>
            {t("settings.theme_dark")}
          </button>
          <button className={`chip ${s.theme === "light" ? "on" : ""}`} onClick={() => s.setTheme("light")}>
            {t("settings.theme_light")}
          </button>
        </div>
        <p className="muted" style={{ fontSize: 12.5 }}>{t("settings.theme_desc")}</p>
      </Card>

      <Card>
        <h3>{t("settings.ui_scale")}</h3>
        <div className="row" style={{ marginTop: 8 }}>
          {[0.9, 1, 1.1, 1.25].map((v) => (
            <button key={v} className={`chip ${s.ui_scale === v ? "on" : ""}`} onClick={() => s.setUiScale(v)}>
              {v === 0.9 ? t("settings.scale_90") : v === 1 ? t("settings.scale_100") : v === 1.1 ? t("settings.scale_110") : t("settings.scale_125")}
            </button>
          ))}
        </div>
        <p className="muted" style={{ fontSize: 12.5 }}>{t("settings.ui_scale_desc")}</p>
      </Card>

      <Card>
        <h3>{t("settings.disable_animations")}</h3>
        <div style={{ marginTop: 8 }}>
          <Toggle checked={s.disable_animations} onChange={s.setNoAnim} label={t("settings.disable_animations")} />
        </div>
        <p className="muted" style={{ fontSize: 12.5 }}>{t("settings.disable_animations_desc")}</p>
      </Card>

      <Card>
        <h3>{t("settings.auto_manage_title")}</h3>
        <div style={{ marginTop: 8 }}>
          <Toggle checked={s.auto_manage_instances} onChange={s.setAutoManage} label={t("settings.auto_manage_title")} />
        </div>
        <p className="muted" style={{ fontSize: 12.5 }}>{t("settings.auto_manage_desc")}</p>
      </Card>

      <Card>
        <h3>{t("update.settings_title")}</h3>
        <div className="row" style={{ gap: 10, alignItems: "center", marginTop: 8 }}>
          <Button icon={<RefreshIcon size={15} />} onClick={() => void checkUpdates()} busy={checking}>
            {checking ? t("update.checking") : t("update.check")}
          </Button>
          {info.data && <Badge tone="muted">v{info.data.version}</Badge>}
        </div>
        <p className="muted" style={{ fontSize: 12.5 }}>{t("update.auto_note")}</p>
      </Card>

      <Card>
        <h3>{t("settings.services_title")}</h3>
        <p className="muted" style={{ fontSize: 12.5 }}>{t("settings.services_desc")}</p>
        <Field label={t("settings.update_feed")} hint={t("settings.update_feed_hint")}>
          <TextInput
            value={services.update_feed_url}
            onChange={(e) => setServices((s) => ({ ...s, update_feed_url: e.target.value }))}
            placeholder="https://cdn.example.com/onyx/latest.json"
            dir="ltr"
          />
        </Field>
        <Field label={t("settings.catalog_url")} hint={t("settings.catalog_url_hint")}>
          <TextInput
            value={services.mods_catalog_url}
            onChange={(e) => setServices((s) => ({ ...s, mods_catalog_url: e.target.value }))}
            placeholder="https://cdn.example.com/onyx/mods/catalog.json"
            dir="ltr"
          />
        </Field>
        <Field label={t("settings.api_url")} hint={t("settings.api_url_hint")}>
          <TextInput
            value={services.onyx_api_url}
            onChange={(e) => setServices((s) => ({ ...s, onyx_api_url: e.target.value }))}
            placeholder="https://api.example.com"
            dir="ltr"
          />
        </Field>
        <Field label={t("settings.api_key")} hint={t("settings.api_key_hint")}>
          <TextInput
            value={services.onyx_api_key}
            onChange={(e) => setServices((s) => ({ ...s, onyx_api_key: e.target.value }))}
            placeholder="onyx_live_…"
            type="password"
            dir="ltr"
          />
        </Field>
        <div className="row" style={{ gap: 8 }}>
          <Button variant="primary" busy={savingServices} onClick={() => void saveServices()}>
            {t("common.save")}
          </Button>
        </div>
        <Note tone="info">{t("settings.services_note")}</Note>
      </Card>

      <Card>
        <h3>{t("settings.data_dir_title")}</h3>
        {info.error ? (
          <ErrorBox error={info.error} onRetry={info.reload} />
        ) : info.data ? (
          <div className="row" style={{ gap: 10, alignItems: "center" }}>
            <span className="mono" style={{ wordBreak: "break-all" }}>{info.data.data_dir}</span>
            <CopyButton text={info.data.data_dir} />
          </div>
        ) : (
          <span className="muted">{t("common.loading")}</span>
        )}
        <p className="muted" style={{ fontSize: 12.5 }}>{t("settings.data_dir_hint")}</p>
        {info.data && (
          <div className="row" style={{ gap: 8 }}>
            <Badge tone="muted">{t("about.version_label")}: {info.data.version}</Badge>
            <Badge tone="muted">{t("about.os_label")}: {info.data.os}</Badge>
          </div>
        )}
      </Card>
    </div>
  );
}

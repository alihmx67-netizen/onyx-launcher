import { useState } from "react";
import { Badge, Button, Card, EmptyState, ErrorBox, Field, PageHeader, Spinner, TextInput } from "../components/ui";
import { AccountIcon } from "../components/icons";
import { SkinPreview } from "../components/SkinPreview";
import { useT } from "../i18n";
import { api } from "../lib/api";
import { useAction, useInvoke } from "../lib/hooks";
import { useRouter } from "../router";
import { LauncherSignInCard } from "../components/LauncherSignInCard";

export default function Account() {
  const t = useT();
  const { navigate } = useRouter();
  const accounts = useInvoke(() => api.accountsList(), []);

  const [offlineName, setOfflineName] = useState("");
  const addAct = useAction();
  const switchAct = useAction();
  const removeAct = useAction();

  const addOffline = async () => {
    if (!offlineName.trim()) return;
    await addAct.run(() => api.accountsOfflineAdd(offlineName.trim()), () => {
      setOfflineName("");
      void accounts.reload();
    });
  };

  return (
    <div className="page">
      <PageHeader title={t("nav.account")} subtitle={t("sub.account")} />
      <LauncherSignInCard />

      <Card>
        <h3>{t("account.list_title")}</h3>
        {accounts.error ? (
          <ErrorBox error={accounts.error} onRetry={accounts.reload} />
        ) : accounts.loading ? (
          <div className="page-loading">
            <Spinner size={20} />
          </div>
        ) : (accounts.data ?? []).length === 0 ? (
          <EmptyState icon={<AccountIcon size={30} />} title={t("account.empty_title")}>
            {t("account.empty_hint")}
          </EmptyState>
        ) : (
          <div className="col" style={{ gap: 8 }}>
            {(accounts.data ?? []).map((a) => (
              <Card key={a.id} className="hover">
                <div className="row" style={{ justifyContent: "space-between" }}>
                  <div className="row" style={{ gap: 12 }}>
                    <div className="skin-slot">
                      {a.skin_url ? <SkinPreview url={a.skin_url} s={3} /> : <AccountIcon size={26} />}
                    </div>
                    <div>
                      <div className="row" style={{ gap: 8 }}>
                        <strong>{a.name}</strong>
                        {a.active && <Badge tone="primary">{t("account.active_badge")}</Badge>}
                        <Badge tone="muted">
                          {a.kind === "offline" ? t("account.kind_offline") : a.kind === "microsoft" ? t("account.kind_microsoft") : t("account.kind_other")}
                        </Badge>
                      </div>
                    </div>
                  </div>
                  <div className="row" style={{ gap: 8 }}>
                    {!a.active && (
                      <Button
                        size="sm"
                        busy={switchAct.busy}
                        onClick={() =>
                          void switchAct.run(() => api.accountsSwitch(a.id), () => void accounts.reload())
                        }
                      >
                        {t("account.switch_btn")}
                      </Button>
                    )}
                    <Button
                      size="sm"
                      variant="danger"
                      busy={removeAct.busy}
                      onClick={() => {
                        if (!window.confirm(t("account.remove_confirm", { n: a.name }))) return;
                        void removeAct.run(() => api.accountsRemove(a.id), () => void accounts.reload());
                      }}
                    >
                      {t("account.remove_btn")}
                    </Button>
                  </div>
                </div>
              </Card>
            ))}
          </div>
        )}
        <hr className="divider" />
        <h3>{t("account.add_offline_title")}</h3>
        <p className="muted" style={{ fontSize: 12.5 }}>{t("account.offline_note")}</p>
        <div className="row" style={{ alignItems: "flex-end" }}>
          <Field label={t("account.offline_name_label")}>
            <TextInput value={offlineName} onChange={(e) => setOfflineName(e.target.value)} placeholder="Steve" />
          </Field>
          <div style={{ paddingBottom: 12 }}>
            <Button variant="primary" busy={addAct.busy} disabled={!offlineName.trim()} onClick={() => void addOffline()}>
              {t("account.add_btn")}
            </Button>
          </div>
        </div>
        {addAct.error && <ErrorBox error={addAct.error} onRetry={addAct.clearError} />}
        {switchAct.error && <ErrorBox error={switchAct.error} onRetry={switchAct.clearError} />}
        {removeAct.error && <ErrorBox error={removeAct.error} onRetry={removeAct.clearError} />}
      </Card>

      <div className="row">
        <Button variant="ghost" onClick={() => navigate("/skins")}>
          {t("account.skin_preview")}
        </Button>
      </div>
    </div>
  );
}

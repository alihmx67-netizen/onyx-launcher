import { Badge, Button, Card, EmptyState, ErrorBox, Note, PageHeader, Spinner } from "../components/ui";
import { AccountIcon } from "../components/icons";
import { SkinPreview } from "../components/SkinPreview";
import { useT } from "../i18n";
import { api } from "../lib/api";
import { useInvoke } from "../lib/hooks";
import { useRouter } from "../router";

export default function Skins() {
  const t = useT();
  const { navigate } = useRouter();
  const accounts = useInvoke(() => api.accountsList(), []);

  return (
    <div className="page">
      <PageHeader
        title={t("nav.skins")}
        subtitle={t("sub.skins")}
        actions={
          <Button size="sm" onClick={() => navigate("/account")}>
            {t("skins.go_account")}
          </Button>
        }
      />

      <Note tone="info">{t("skins.note")}</Note>

      {accounts.error ? (
        <ErrorBox error={accounts.error} onRetry={accounts.reload} />
      ) : accounts.loading ? (
        <div className="page-loading">
          <Spinner size={22} />
        </div>
      ) : (accounts.data ?? []).length === 0 ? (
        <EmptyState icon={<AccountIcon size={32} />} title={t("skins.no_account")} />
      ) : (
        <div className="grid">
          {(accounts.data ?? []).map((a) => (
            <Card key={a.id} className="hover">
              <div className="row" style={{ justifyContent: "space-between" }}>
                <strong>{a.name}</strong>
                <div className="row" style={{ gap: 6 }}>
                  {a.active && <Badge tone="primary">{t("common.active")}</Badge>}
                  <Badge tone="muted">
                    {a.kind === "offline" ? t("skins.kind_offline") : a.kind === "microsoft" ? t("skins.kind_microsoft") : a.kind}
                  </Badge>
                </div>
              </div>
              <hr className="divider" />
              {a.skin_url ? (
                <div className="row" style={{ gap: 18, alignItems: "flex-start" }}>
                  <div className="col" style={{ alignItems: "center", gap: 6 }}>
                    <SkinPreview url={a.skin_url} s={5} />
                    <span className="muted" style={{ fontSize: 11.5 }}>{t("skins.preview_title")}</span>
                  </div>
                  <div className="col" style={{ gap: 6, minWidth: 0, flex: 1 }}>
                    <span className="muted" style={{ fontSize: 11.5 }}>skin_url</span>
                    <span className="mono" style={{ wordBreak: "break-all", fontSize: 11 }}>{a.skin_url}</span>
                  </div>
                </div>
              ) : (
                <Note tone="warn">{t("skins.no_skin")}</Note>
              )}
            </Card>
          ))}
        </div>
      )}
    </div>
  );
}

import { Badge, Button, Card, EmptyState, ErrorBox, Note, PageHeader, Spinner } from "../components/ui";
import { CapesIcon } from "../components/icons";
import { useT } from "../i18n";
import { api } from "../lib/api";
import { useInvoke } from "../lib/hooks";
import { useRouter } from "../router";

export default function Capes() {
  const t = useT();
  const { navigate } = useRouter();
  const accounts = useInvoke(() => api.accountsList(), []);
  const active = (accounts.data ?? []).find((a) => a.active) ?? null;

  return (
    <div className="page">
      <PageHeader title={t("nav.capes")} subtitle={t("sub.capes")} />

      <Card className="setup">
        <div className="setup-head">
          <CapesIcon size={20} />
          <strong>{t("nav.capes")}</strong>
        </div>
        <p style={{ marginTop: 4 }}>{t("capes.note")}</p>
        <a href="https://www.minecraft.net" target="_blank" rel="noreferrer">
          {t("capes.official_link")}
        </a>
      </Card>

      <Note tone="info">{t("capes.skin_note")}</Note>

      {accounts.error ? (
        <ErrorBox error={accounts.error} onRetry={accounts.reload} />
      ) : accounts.loading ? (
        <div className="page-loading">
          <Spinner size={22} />
        </div>
      ) : (accounts.data ?? []).length === 0 ? (
        <EmptyState icon={<CapesIcon size={30} />} title={t("capes.no_account")} />
      ) : (
        <Card>
          <h3>{t("capes.active_account")}</h3>
          {active ? (
            <div className="row" style={{ gap: 10 }}>
              <strong>{active.name}</strong>
              <Badge tone="primary">{t("common.active")}</Badge>
              <Badge tone="muted">{active.kind === "microsoft" ? t("account.kind_microsoft") : t("account.kind_offline")}</Badge>
            </div>
          ) : (
            <div className="row" style={{ gap: 10 }}>
              <span className="muted">{t("capes.no_account")}</span>
              <Button size="sm" onClick={() => navigate("/account")}>
                {t("home.go_account")}
              </Button>
            </div>
          )}
        </Card>
      )}
    </div>
  );
}

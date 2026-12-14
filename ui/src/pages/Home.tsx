import { useEffect, useState } from "react";
import { Badge, Button, Card, Select } from "../components/ui";
import { PlayOutlineIcon } from "../components/icons";
import { PlayerHead } from "../components/PlayerHead";
import { useT } from "../i18n";
import { api } from "../lib/api";
import { useInvoke } from "../lib/hooks";
import { loaderLabel } from "../lib/loaderLabel";
import { greetingKey, timeAgo } from "../lib/utils";
import { useRouter } from "../router";
import { useGame } from "../store/game";
import { useSettings } from "../store/settings";

/** Home: player card (real skin) + quick play + a calm status strip. */
export default function Home() {
  const t = useT();
  const lang = useSettings((s) => s.lang);
  const { navigate } = useRouter();
  const launchGame = useGame((s) => s.launch);

  const instances = useInvoke(() => api.instancesList(), []);
  const accounts = useInvoke(() => api.accountsList(), []);
  const msAuth = useInvoke(() => api.msAuthStatus(), []);

  const list = instances.data ?? [];
  const [pickedId, setPickedId] = useState("");
  useEffect(() => {
    if (pickedId) return;
    const sorted = [...list].sort((a, b) => (b.last_played ?? "").localeCompare(a.last_played ?? ""));
    if (sorted[0]) setPickedId(sorted[0].id);
  }, [list, pickedId]);

  const picked = list.find((i) => i.id === pickedId) ?? null;
  const account = (accounts.data ?? []).find((a) => a.active) ?? (accounts.data ?? [])[0] ?? null;
  const greeting = t(`greeting.${greetingKey(new Date().getHours())}`, {
    name: account?.name ?? t("greeting.name_default"),
  });

  const launch = () => {
    if (!picked) return;
    void launchGame(picked.id, picked.name, account?.id ?? null);
  };

  return (
    <div className="page home-page">
      <h1 className="home-greeting">{greeting}</h1>

      <div className="home-hero">
        {/* player card */}
        <Card className="player-card">
          <div className="player-head-wrap">
            <PlayerHead url={account?.skin_url ?? null} size={112} />
          </div>
          <div className="player-meta">
            {account ? (
              <>
                <strong className="player-name">{account.name}</strong>
                <Badge tone={account.kind === "microsoft" ? "ok" : "muted"}>
                  {account.kind === "microsoft" ? "Microsoft" : t("home.offline_player")}
                </Badge>
                <span className="muted player-uuid" dir="ltr">
                  {account.id}
                </span>
              </>
            ) : (
              <>
                <strong className="player-name">{t("home.not_signed_in")}</strong>
                <span className="muted">{t("home.personalize_hint")}</span>
              </>
            )}
            <div className="row" style={{ marginTop: 10 }}>
              <Button size="sm" variant="primary" onClick={() => navigate("/account")}>
                {account ? t("nav.account") : t("home.sign_in_ms")}
              </Button>
            </div>

          </div>
        </Card>

        {/* quick play */}
        <Card className="quickplay-card">
          <span className="muted home-label">{t("home.quick_play")}</span>
          {list.length === 0 ? (
            <div className="col" style={{ gap: 10 }}>
              <strong>{t("home.no_instances")}</strong>
              <span className="muted">{t("home.no_instances_hint")}</span>
              <Button variant="primary" onClick={() => navigate("/instances")}>
                {t("home.create_instance")}
              </Button>
            </div>
          ) : (
            <>
              <Select
                value={pickedId}
                onChange={(e) => setPickedId(e.target.value)}
                options={list.map((i) => ({
                  value: i.id,
                  label: `${i.name} — ${i.mc_version} (${loaderLabel(i.loader)})`,
                }))}
              />
              {picked && (
                <span className="muted" style={{ fontSize: 12.5 }}>
                  {loaderLabel(picked.loader)} · {t("common.last_played")}: {timeAgo(picked.last_played, lang)}
                </span>
              )}
              <Button variant="primary" size="hero" onClick={launch} icon={<PlayOutlineIcon size={24} />}>
                {t("home.play_now")}
              </Button>
            </>
          )}
        </Card>
      </div>

      <div className="status-strip">
        <span className="status-item">
          {msAuth.data?.configured ? <Badge tone="ok">{t("home.status_configured")}</Badge> : <Badge tone="warn">{t("home.status_not_configured")}</Badge>}
          <span className="muted">{t("home.status_auth")}</span>
        </span>
        <span className="status-item">
          <Badge tone="muted">{list.length}</Badge>
          <span className="muted">{t("home.stat_instances")}</span>
        </span>
      </div>
    </div>
  );
}

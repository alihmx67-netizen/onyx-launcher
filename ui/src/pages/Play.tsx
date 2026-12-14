import { useEffect, useState } from "react";
import { Badge, Button, Card, EmptyState, ErrorBox, Field, Note, PageHeader, Select, Spinner } from "../components/ui";
import { PlayOutlineIcon, StopIcon, TerminalIcon } from "../components/icons";
import { Terminal } from "../components/Terminal";
import { useT } from "../i18n";
import { api } from "../lib/api";
import { errMsg, useAction, useInvoke, useTauriEvent } from "../lib/hooks";
import { loaderLabel } from "../lib/loaderLabel";
import type { GameEvent } from "../lib/types";
import { useRouter } from "../router";
import { useGame } from "../store/game";

type PlayStatus = "idle" | "launching" | "running" | "exited" | "crashed";

interface PlayEventState {
  status: PlayStatus;
  exitedCode: number | null;
  crashReason: string | null;
}

export default function Play() {
  const t = useT();
  const { navigate, params } = useRouter();
  const instances = useInvoke(() => api.instancesList(), []);
  const accounts = useInvoke(() => api.accountsList(), []);

  const [instanceId, setInstanceId] = useState<string>(
    params.instance ?? (typeof localStorage !== "undefined" ? localStorage.getItem("onyx.play.instance") : null) ?? "",
  );
  const [accountId, setAccountId] = useState<string>("");
  const [lines, setLines] = useState<string[]>([]);
  const [eventState, setEventState] = useState<PlayEventState>({ status: "idle", exitedCode: null, crashReason: null });
  const [launchedNote, setLaunchedNote] = useState(false);
  const [cancelNote, setCancelNote] = useState(false);

  const launchAct = useAction();
  const cancelAct = useAction();

  // pick defaults once data arrives
  useEffect(() => {
    if (!instanceId && instances.data && instances.data.length > 0) {
      const sorted = [...instances.data].sort((a, b) => (b.last_played ?? "").localeCompare(a.last_played ?? ""));
      setInstanceId(sorted[0].id);
    }
  }, [instances.data, instanceId]);

  useEffect(() => {
    if (instanceId && typeof localStorage !== "undefined") {
      localStorage.setItem("onyx.play.instance", instanceId);
    }
  }, [instanceId]);

  useEffect(() => {
    if (!accountId && accounts.data && accounts.data.length > 0) {
      const active = accounts.data.find((a) => a.active);
      setAccountId(active?.id ?? accounts.data[0].id);
    }
  }, [accounts.data, accountId]);

  // live game events
  useTauriEvent<GameEvent>("game-event", (ev) => {
    const obj = ev as Record<string, unknown>;
    // Event payloads from the backend: {type:"log"|"started"|"exited"|"crashed", ...}
    if (obj.type === "log") {
      const line = typeof obj.line === "string" ? obj.line : "";
      setLines((prev) => [...prev.slice(-499), line]);
    } else if (obj.type === "started") {
      setEventState({ status: "running", exitedCode: null, crashReason: null });
      setLines((prev) => [...prev.slice(-499), "[ONYX] game started"]);
    } else if (obj.type === "exited") {
      const code = typeof obj.code === "number" ? obj.code : 0;
      setEventState((prev) => ({ status: "exited", exitedCode: code, crashReason: prev.crashReason }));
      setLines((prev) => [...prev.slice(-499), `[ONYX] game exited (code ${code})`]);
    } else if (obj.type === "crashed") {
      const reason = typeof obj.reason === "string" ? obj.reason : "unknown";
      setEventState((prev) => ({ status: "crashed", exitedCode: prev.exitedCode, crashReason: reason }));
      setLines((prev) => [...prev.slice(-499), `[ONYX] game crashed: ${reason}`]);
    }
  });

  const instance = (instances.data ?? []).find((i) => i.id === instanceId) ?? null;
  const account = (accounts.data ?? []).find((a) => a.id === accountId) ?? null;

  // Validate the Microsoft session as soon as the player reaches the Play
  // page (and whenever they pick another account). The backend refreshes the
  // tokens when needed; an expired grant is surfaced before the launch click.
  const [sessionCheck, setSessionCheck] = useState<{
    status: "idle" | "checking" | "ok" | "needs_login" | "warning";
    message?: string;
  }>({ status: "idle" });

  useEffect(() => {
    if (!account || account.kind !== "microsoft") {
      setSessionCheck({ status: "idle" });
      return;
    }
    let cancelled = false;
    setSessionCheck({ status: "checking" });
    api
      .accountsRefresh(account.id)
      .then((r) => {
        if (cancelled) return;
        if (!r.ok) {
          setSessionCheck({ status: "needs_login", message: r.error });
        } else if (r.warning) {
          setSessionCheck({ status: "warning", message: r.warning });
        } else {
          setSessionCheck({ status: "ok" });
        }
      })
      .catch((e) => {
        if (!cancelled) setSessionCheck({ status: "warning", message: errMsg(e) });
      });
    return () => {
      cancelled = true;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [account?.id, account?.kind]);

  const launch = async () => {
    if (!instance) return;
    setLaunchedNote(false);
    setCancelNote(false);
    setEventState({ status: "launching", exitedCode: null, crashReason: null });
    // Launch through the shared session store: it shows the 3D launch overlay,
    // switches the active account first (Microsoft sessions keep their tokens) and
    // never passes account_name (the backend would treat that as an offline name).
    const result = await launchAct.run(
      () => useGame.getState().launch(instance.id, instance.name, account?.id ?? null),
      () => {
        setLaunchedNote(true);
        setLines((prev) => [...prev.slice(-499), `[ONYX] launch command sent for "${instance.name}"`]);
      },
    );
    if (result === null) {
      setEventState((prev) => (prev.status === "launching" ? { status: "idle", exitedCode: null, crashReason: null } : prev));
    }
  };

  const cancel = async () => {
    await cancelAct.run(() => api.launchCancel(), () => setCancelNote(true));
  };

  const statusBadge = () => {
    switch (eventState.status) {
      case "running":
        return <Badge tone="ok">{t("play.status_running")}</Badge>;
      case "launching":
        return <Badge tone="primary">{t("play.status_launching")}</Badge>;
      case "exited":
        return <Badge tone="muted">{t("play.status_exited")}</Badge>;
      case "crashed":
        return <Badge tone="danger">{t("play.status_crashed")}</Badge>;
      default:
        return <Badge tone="muted">{t("play.status_idle")}</Badge>;
    }
  };

  return (
    <div className="page">
      <PageHeader title={t("nav.play")} subtitle={t("sub.play")} actions={statusBadge()} />

      <Card>
        <p className="muted" style={{ marginTop: 0 }}>{t("play.hint")}</p>
        {instances.error ? (
          <ErrorBox error={instances.error} onRetry={instances.reload} />
        ) : (instances.data ?? []).length === 0 ? (
          <EmptyState icon={<PlayOutlineIcon size={30} />} title={t("instances.empty_title")}>
            {t("instances.empty_hint")}
          </EmptyState>
        ) : (
          <div className="row" style={{ alignItems: "flex-end" }}>
            <Field label={t("play.pick_instance")}>
              <Select
                value={instanceId}
                onChange={(e) => setInstanceId(e.target.value)}
                options={(instances.data ?? []).map((i) => ({
                  value: i.id,
                  label: `${i.name} — ${i.mc_version} (${loaderLabel(i.loader)})`,
                }))}
                style={{ minWidth: 260 }}
              />
            </Field>
            <Field label={t("play.pick_account")}>
              {(accounts.data ?? []).length === 0 ? (
                <div className="col" style={{ gap: 6 }}>
                  <span className="muted" style={{ fontSize: 12.5 }}>{t("play.no_accounts")}</span>
                  <Button size="sm" onClick={() => navigate("/account")}>
                    {t("play.go_account")}
                  </Button>
                </div>
              ) : (
                <Select
                  value={accountId}
                  onChange={(e) => setAccountId(e.target.value)}
                  options={(accounts.data ?? []).map((a) => ({
                    value: a.id,
                    label: `${a.name} (${a.kind === "offline" ? t("account.kind_offline") : a.kind === "microsoft" ? t("account.kind_microsoft") : a.kind})`,
                  }))}
                  style={{ minWidth: 200 }}
                />
              )}
            </Field>
            <div className="row" style={{ gap: 8, paddingBottom: 12 }}>
              <Button
                variant="primary"
                busy={launchAct.busy}
                disabled={
                  !instance ||
                  eventState.status === "running" ||
                  eventState.status === "launching" ||
                  (account?.kind === "microsoft" &&
                    (sessionCheck.status === "checking" || sessionCheck.status === "needs_login"))
                }
                onClick={() => void launch()}
                icon={<PlayOutlineIcon size={16} />}
              >
                {t("play.launch")}
              </Button>
              <Button
                variant="danger"
                busy={cancelAct.busy}
                disabled={eventState.status !== "launching" && eventState.status !== "running"}
                onClick={() => void cancel()}
                icon={<StopIcon size={16} />}
              >
                {t("play.cancel")}
              </Button>
            </div>
          </div>
        )}

        {instance && (
          <div className="row" style={{ gap: 8, alignItems: "center", marginTop: 4 }}>
            <span className="muted">{t("play.selected_instance")}</span>
            <strong>{instance.name}</strong>
            <Badge tone="muted">{instance.mc_version}</Badge>
            <Badge tone="primary">{loaderLabel(instance.loader)}</Badge>
          </div>
        )}

        {account?.kind === "microsoft" && sessionCheck.status === "checking" && (
          <div className="row" style={{ gap: 8, alignItems: "center" }}>
            <Spinner size={14} />
            <span className="muted" style={{ fontSize: 12.5 }}>{t("account.session_checking")}</span>
          </div>
        )}
        {account?.kind === "microsoft" && sessionCheck.status === "ok" && (
          <Note tone="ok">{t("account.session_ok")}</Note>
        )}
        {account?.kind === "microsoft" && sessionCheck.status === "needs_login" && (
          <Note tone="danger">
            <div>{t("account.session_expired")}</div>
            {sessionCheck.message && (
              <div className="muted" style={{ fontSize: 12, marginTop: 4 }} dir="auto">{sessionCheck.message}</div>
            )}
            <Button size="sm" style={{ marginTop: 8 }} onClick={() => navigate("/account")}>
              {t("account.relogin_btn")}
            </Button>
          </Note>
        )}
        {account?.kind === "microsoft" && sessionCheck.status === "warning" && (
          <Note tone="warn">{t("account.session_warning", { e: sessionCheck.message ?? "" })}</Note>
        )}

        <div className="col" style={{ gap: 6 }}>
          {launchAct.error && <ErrorBox error={launchAct.error} onRetry={launchAct.clearError} />}
          {launchedNote && <Note tone="ok">{t("play.launched_note")}</Note>}
          {cancelNote && <Note tone="info">{t("play.cancel_note")}</Note>}
          {eventState.crashReason && (
            <Note tone="danger">
              {t("play.crashed_reason", { r: eventState.crashReason })}{" "}
              <Button size="sm" onClick={() => navigate("/diagnostics", instance ? { instance: instance.id } : undefined)}>
                {t("play.open_diagnostics")}
              </Button>
            </Note>
          )}
          {eventState.status === "exited" && !eventState.crashReason && (
            <Note tone="info">{t("play.exited_code", { n: eventState.exitedCode ?? 0 })}</Note>
          )}
        </div>
      </Card>

      <div className="row" style={{ justifyContent: "space-between" }}>
        <h3 style={{ display: "flex", alignItems: "center", gap: 8 }}>
          <TerminalIcon size={18} /> {t("play.log_title")}
        </h3>
        <div className="row">
          {eventState.status === "launching" && <Spinner size={14} />}
          <Button size="sm" variant="ghost" onClick={() => setLines([])} disabled={lines.length === 0}>
            {t("play.clear_log")}
          </Button>
        </div>
      </div>
      <Terminal lines={lines} />
    </div>
  );
}

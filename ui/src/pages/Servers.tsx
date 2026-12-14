import { useEffect, useState } from "react";
import {
  Badge,
  Button,
  Card,
  EmptyState,
  ErrorBox,
  Field,
  Note,
  PageHeader,
  Select,
  Spinner,
  TextInput,
} from "../components/ui";
import { ServersIcon, TerminalIcon } from "../components/icons";
import { Terminal } from "../components/Terminal";
import { useT } from "../i18n";
import { api } from "../lib/api";
import { errMsg, useAction, useInvoke, useTauriEvent } from "../lib/hooks";
import type { ServerInfo } from "../lib/types";
import { formatMb } from "../lib/utils";
import { useSettings } from "../store/settings";

interface ServerUiState {
  pid: number | null;
  running: boolean;
}

export default function Servers() {
  const t = useT();
  const lang = useSettings((s) => s.lang);
  const servers = useInvoke(() => api.serversList(), []);

  const [states, setStates] = useState<Record<string, ServerUiState>>({});
  const [lines, setLines] = useState<string[]>([]);
  const [command, setCommand] = useState("");
  const [activeServer, setActiveServer] = useState<string>("");
  const [notice, setNotice] = useState<string | null>(null);

  const createAct = useAction();
  const eulaAct = useAction();
  const startAct = useAction();
  const stopAct = useAction();
  const commandAct = useAction();
  const backupAct = useAction();

  const [createOpen, setCreateOpen] = useState(false);
  const [backupFor, setBackupFor] = useState<ServerInfo | null>(null);
  const [backupNote, setBackupNote] = useState("");

  // live server output
  useTauriEvent<unknown>("server-log", (payload) => {
    let line: string | null = null;
    let id: string | null = null;
    if (typeof payload === "string") {
      line = payload;
    } else if (payload && typeof payload === "object") {
      const o = payload as Record<string, unknown>;
      if (typeof o.id === "string") id = o.id;
      if (typeof o.line === "string") line = o.line;
      else if (typeof o.log === "string") line = o.log;
      else if (typeof o.message === "string") line = o.message;
    }
    if (line == null) return;
    if (id && activeServer && id !== activeServer) return;
    setLines((prev) => [...prev.slice(-499), line!]);
  });

  // pick the first server for the console once loaded
  useEffect(() => {
    if (!activeServer && (servers.data ?? []).length > 0) setActiveServer(servers.data![0].id);
  }, [servers.data, activeServer]);

  const createServer = async (payload: { name: string; mc_version: string; server_type: string; ram_mb: number; max_players: number }) => {
    await createAct.run(async () => {
      await api.serversCreate(payload);
      return true;
    }, () => {
      setCreateOpen(false);
      setNotice(t("servers.created_note", { n: payload.name }));
      void servers.reload();
    });
  };

  const acceptEula = async (s: ServerInfo) => {
    await eulaAct.run(() => api.serversAcceptEula(s.id), () => {
      setNotice(t("servers.eula_note_done"));
      void servers.reload();
    });
  };

  const start = async (s: ServerInfo) => {
    await startAct.run(() => api.serversStart(s.id), (r) => {
      setStates((prev) => ({ ...prev, [s.id]: { pid: r.pid, running: true } }));
      setNotice(t("servers.started_note", { n: r.pid }));
    });
  };

  const stop = async (s: ServerInfo) => {
    await stopAct.run(() => api.serversStop(s.id), () => {
      setStates((prev) => ({ ...prev, [s.id]: { pid: null, running: false } }));
      setNotice(t("servers.stopped_note"));
    });
  };

  const sendCommand = async () => {
    const s = (servers.data ?? []).find((x) => x.id === activeServer);
    if (!s || !command.trim()) return;
    const cmd = command.trim();
    await commandAct.run(() => api.serversCommand(s.id, cmd), () => {
      setLines((prev) => [...prev.slice(-499), `> ${cmd}`]);
      setNotice(t("servers.command_sent_note"));
      setCommand("");
    });
  };

  const doBackup = async () => {
    const s = backupFor;
    if (!s) return;
    await backupAct.run(() => api.serversBackup(s.id, backupNote.trim()), (r) => {
      setBackupFor(null);
      setNotice(t("servers.backup_done_note", { p: r.path }));
      setBackupNote("");
    });
  };

  return (
    <div className="page">
      <PageHeader
        title={t("nav.servers")}
        subtitle={t("sub.servers")}
        actions={
          <Button size="sm" variant="primary" onClick={() => setCreateOpen(true)}>
            {t("servers.create_title")}
          </Button>
        }
      />

      {notice && <Note tone="ok">{notice}</Note>}
      {(createAct.error || eulaAct.error || startAct.error || stopAct.error || commandAct.error || backupAct.error) && (
        <ErrorBox
          error={createAct.error ?? eulaAct.error ?? startAct.error ?? stopAct.error ?? commandAct.error ?? backupAct.error}
          onRetry={() => {
            createAct.clearError();
            eulaAct.clearError();
            startAct.clearError();
            stopAct.clearError();
            commandAct.clearError();
            backupAct.clearError();
          }}
        />
      )}

      {createOpen && <CreateServerModal onClose={() => setCreateOpen(false)} onCreate={createServer} />}

      {servers.error ? (
        <ErrorBox error={servers.error} onRetry={servers.reload} />
      ) : servers.loading ? (
        <div className="page-loading">
          <Spinner size={22} />
        </div>
      ) : (servers.data ?? []).length === 0 ? (
        <EmptyState icon={<ServersIcon size={32} />} title={t("servers.empty_title")}>
          {t("servers.empty_hint")}
        </EmptyState>
      ) : (
        <div className="col">
          {(servers.data ?? []).map((s) => {
            const st = states[s.id];
            return (
              <Card key={s.id} className="hover" onClick={undefined}>
                <div className="row" style={{ justifyContent: "space-between", alignItems: "flex-start" }}>
                  <div>
                    <div className="row" style={{ gap: 8 }}>
                      <strong>{s.name}</strong>
                      <Badge tone="muted">{s.server_type}</Badge>
                      <Badge tone="muted">{s.mc_version}</Badge>
                      {st?.running ? <Badge tone="ok">{t("servers.running_badge")}</Badge> : <Badge tone="muted">{t("servers.stopped_badge")}</Badge>}
                      {s.eula_accepted ? <Badge tone="ok">{t("servers.eula_accepted_badge")}</Badge> : <Badge tone="warn">{t("servers.eula_pending_badge")}</Badge>}
                    </div>
                    <div className="row muted" style={{ gap: 14, marginTop: 6, fontSize: 12.5 }}>
                      <span>
                        {t("servers.ram_short", { n: s.ram_mb })} · {t("servers.players_max_label")}: {s.max_players} · {t("servers.port_label")}: {s.port}
                      </span>
                      {st?.pid != null && (
                        <span>
                          {t("servers.pid_label")}: <span className="mono">{st.pid}</span>
                        </span>
                      )}
                    </div>
                  </div>
                  <div className="row" style={{ gap: 8 }}>
                    {s.eula_accepted ? (
                      <>
                        <Button size="sm" variant="primary" busy={startAct.busy} onClick={() => void start(s)} disabled={st?.running}>
                          {t("servers.start_btn")}
                        </Button>
                        <Button size="sm" variant="danger" busy={stopAct.busy} onClick={() => void stop(s)} disabled={!st?.running}>
                          {t("servers.stop_btn")}
                        </Button>
                      </>
                    ) : (
                      <Button size="sm" variant="primary" busy={eulaAct.busy} onClick={() => void acceptEula(s)}>
                        {t("servers.accept_eula_btn")}
                      </Button>
                    )}
                    <Button size="sm" onClick={() => setBackupFor(s)}>
                      {t("servers.backup_btn")}
                    </Button>
                    <Button size="sm" variant="ghost" onClick={() => setActiveServer(s.id)}>
                      {t("servers.console_title")}
                    </Button>
                  </div>
                </div>
                {!s.eula_accepted && (
                  <div className="col" style={{ gap: 6, marginTop: 10 }}>
                    <Note tone="warn">
                      {t("servers.eula_body")}{" "}
                      <a href="https://aka.ms/MinecraftEULA" target="_blank" rel="noreferrer">
                        {t("servers.eula_link")}
                      </a>
                    </Note>
                  </div>
                )}
              </Card>
            );
          })}
        </div>
      )}

      {(servers.data ?? []).length > 0 && (
        <Card>
          <div className="row" style={{ justifyContent: "space-between" }}>
            <h3 style={{ display: "flex", gap: 8, alignItems: "center" }}>
              <TerminalIcon size={17} /> {t("servers.console_title")}
            </h3>
            <div className="row" style={{ gap: 10 }}>
              <Select
                value={activeServer}
                onChange={(e) => setActiveServer(e.target.value)}
                options={(servers.data ?? []).map((s) => ({ value: s.id, label: s.name }))}
                style={{ minWidth: 180 }}
              />
              <Button size="sm" variant="ghost" onClick={() => setLines([])}>
                {t("play.clear_log")}
              </Button>
            </div>
          </div>
          <Note tone="info">{t("servers.log_note")}</Note>
          <Terminal lines={lines} height={280} />
          <div className="row" style={{ marginTop: 10, alignItems: "flex-end" }}>
            <Field label={t("servers.command_label")} hint={t("servers.command_hint")}>
              <TextInput
                value={command}
                onChange={(e) => setCommand(e.target.value)}
                onKeyDown={(e) => e.key === "Enter" && void sendCommand()}
                dir="ltr"
                placeholder="list"
              />
            </Field>
            <div style={{ paddingBottom: 12 }}>
              <Button variant="primary" busy={commandAct.busy} disabled={!command.trim()} onClick={() => void sendCommand()}>
                {t("servers.send_btn")}
              </Button>
            </div>
          </div>
          <p className="muted" style={{ fontSize: 11.5, margin: 0 }}>{t("servers.no_delete_note")}</p>
        </Card>
      )}

      {backupFor && (
        <div className="modal-overlay" onMouseDown={(e) => e.target === e.currentTarget && setBackupFor(null)}>
          <div className="modal">
            <div className="modal-head">
              <h3>{t("servers.backups_title")} — {backupFor.name}</h3>
            </div>
            <Field label={`${t("servers.backup_note_label")} (${t("common.optional")})`}>
              <TextInput value={backupNote} onChange={(e) => setBackupNote(e.target.value)} />
            </Field>
            <div className="row" style={{ justifyContent: "flex-end" }}>
              <Button onClick={() => setBackupFor(null)}>{t("common.cancel")}</Button>
              <Button variant="primary" busy={backupAct.busy} onClick={() => void doBackup()}>
                {t("servers.backup_btn")}
              </Button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

function CreateServerModal({
  onClose,
  onCreate,
}: {
  onClose: () => void;
  onCreate: (p: { name: string; mc_version: string; server_type: string; ram_mb: number; max_players: number }) => Promise<void>;
}) {
  const t = useT();
  const [name, setName] = useState("");
  const [version, setVersion] = useState("1.21.1");
  const [type, setType] = useState("vanilla");
  const [ram, setRam] = useState("2048");
  const [players, setPlayers] = useState("10");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const invalid = !name.trim() || !version.trim();

  const submit = async () => {
    setBusy(true);
    setError(null);
    try {
      await onCreate({
        name: name.trim(),
        mc_version: version.trim(),
        server_type: type,
        ram_mb: Math.max(512, Number(ram) || 2048),
        max_players: Math.max(1, Number(players) || 10),
      });
    } catch (e) {
      setError(errMsg(e));
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="modal-overlay" onMouseDown={(e) => e.target === e.currentTarget && onClose()}>
      <div className="modal">
        <div className="modal-head">
          <h3>{t("servers.create_title")}</h3>
        </div>
        <Field label={t("servers.name_label")}>
          <TextInput value={name} onChange={(e) => setName(e.target.value)} placeholder="My Server" />
        </Field>
        <Field label={t("servers.version_label")}>
          <TextInput value={version} onChange={(e) => setVersion(e.target.value)} dir="ltr" placeholder="1.21.1" />
        </Field>
        <Field label={t("servers.type_label")}>
          <Select
            value={type}
            onChange={(e) => setType(e.target.value)}
            options={[
              { value: "vanilla", label: t("servers.type_vanilla") },
              { value: "paper", label: t("servers.type_paper") },
              { value: "fabric", label: t("servers.type_fabric") },
            ]}
          />
        </Field>
        <div className="row">
          <Field label={t("servers.ram_label")}>
            <Select
              value={ram}
              onChange={(e) => setRam(e.target.value)}
              options={[1024, 2048, 4096, 8192].map((n) => ({ value: String(n), label: formatMb(n, "en") }))}
            />
          </Field>
          <Field label={t("servers.players_label")}>
            <TextInput type="number" min={1} value={players} onChange={(e) => setPlayers(e.target.value)} />
          </Field>
        </div>
        <Note tone="info">{t("servers.eula_body")}</Note>
        {error && <ErrorBox error={error} onRetry={() => setError(null)} />}
        <div className="row" style={{ justifyContent: "flex-end", marginTop: 10 }}>
          <Button onClick={onClose}>{t("common.cancel")}</Button>
          <Button variant="primary" busy={busy} disabled={invalid} onClick={() => void submit()}>
            {t("servers.create_btn")}
          </Button>
        </div>
      </div>
    </div>
  );
}

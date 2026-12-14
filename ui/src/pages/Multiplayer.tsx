import { useState } from "react";
import {
  Badge,
  Button,
  Card,
  EmptyState,
  ErrorBox,
  Field,
  IconBtn,
  Note,
  PageHeader,
  Select,
  TextInput,
} from "../components/ui";
import { MultiplayerIcon, PlayOutlineIcon, TrashIcon } from "../components/icons";
import { useT } from "../i18n";
import { api } from "../lib/api";
import { errMsg, useAction, useInvoke } from "../lib/hooks";
import { serverArgs } from "../lib/utils";
import { useRouter } from "../router";
import { useSettings } from "../store/settings";
import type { Instance, QuickServer } from "../lib/types";

export default function Multiplayer() {
  const t = useT();
  const { navigate } = useRouter();
  const settings = useSettings();
  const instances = useInvoke(() => api.instancesList(), []);

  const [name, setName] = useState("");
  const [address, setAddress] = useState("");
  const [addError, setAddError] = useState<string | null>(null);
  const [instanceId, setInstanceId] = useState("");
  const [targetServer, setTargetServer] = useState("");
  const [busy, setBusy] = useState(false);
  const [joinError, setJoinError] = useState<string | null>(null);
  const [joinedNote, setJoinedNote] = useState<string | null>(null);

  const servers = settings.quick_servers;

  const addServer = () => {
    setAddError(null);
    if (!address.trim()) {
      setAddError(t("common.required_field"));
      return;
    }
    const entry: QuickServer = {
      name: name.trim() || address.trim(),
      address: address.trim(),
    };
    settings.setQuickServers([...servers, entry]);    setName("");
    setAddress("");
  };

  const removeServer = (s: QuickServer) => {
    if (!window.confirm(t("multiplayer.remove_confirm", { n: s.name }))) return;
    settings.setQuickServers(servers.filter((x) => x.address !== s.address));
  };

  const quickJoin = async () => {
    setJoinError(null);
    setJoinedNote(null);
    const inst = (instances.data ?? []).find((i) => i.id === instanceId) as Instance | undefined;
    const sv = servers.find((s) => s.address === targetServer);
    if (!inst || !sv) return;
    setBusy(true);
    try {
      const patched: Instance = { ...inst, extra_game_args: serverArgs(sv.address) };
      await api.instancesUpdate(patched);
      await api.launchInstance(inst.id);
      setJoinedNote(t("multiplayer.joined_note", { a: sv.address }));
      void instances.reload();
    } catch (e) {
      setJoinError(errMsg(e));
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="page">
      <PageHeader title={t("nav.multiplayer")} subtitle={t("sub.multiplayer")} />

      <Note tone="info">{t("multiplayer.stored_note")}</Note>

      <Card>
        <h3>{t("multiplayer.saved_servers")}</h3>
        {servers.length === 0 ? (
          <EmptyState icon={<MultiplayerIcon size={30} />} title={t("multiplayer.no_servers")} />
        ) : (
          <div className="col" style={{ gap: 8 }}>
            {servers.map((s) => (
              <div key={s.address} className="row" style={{ justifyContent: "space-between", border: "1px solid var(--border)", borderRadius: 10, padding: "8px 12px" }}>
                <div className="row" style={{ gap: 10 }}>
                  <strong>{s.name}</strong>
                  <span className="mono">{s.address}</span>
                </div>
                <IconBtn title={t("common.remove")} className="btn-danger" onClick={() => removeServer(s)}>
                  <TrashIcon size={15} />
                </IconBtn>
              </div>
            ))}
          </div>
        )}
        <hr className="divider" />
        <div className="row" style={{ alignItems: "flex-end" }}>
          <Field label={`${t("multiplayer.name_label")} (${t("common.optional")})`}>
            <TextInput value={name} onChange={(e) => setName(e.target.value)} placeholder="Hypixel" />
          </Field>
          <Field label={t("multiplayer.address_label")} hint={t("multiplayer.address_hint")}>
            <TextInput value={address} onChange={(e) => setAddress(e.target.value)} dir="ltr" placeholder="mc.example.net" />
          </Field>
          <div style={{ paddingBottom: 12 }}>
            <Button variant="primary" onClick={addServer}>
              {t("multiplayer.add_btn")}
            </Button>
          </div>
        </div>
        {addError && <ErrorBox error={addError} onRetry={() => setAddError(null)} />}
      </Card>

      <Card>
        <h3>{t("multiplayer.quick_join_title")}</h3>
        {servers.length === 0 || (instances.data ?? []).length === 0 ? (
          <Note tone="warn">{servers.length === 0 ? t("multiplayer.no_servers") : t("instances.empty_title")}</Note>
        ) : (
          <div className="row" style={{ alignItems: "flex-end" }}>
            <Field label={t("multiplayer.saved_servers")}>
              <Select
                value={targetServer}
                onChange={(e) => setTargetServer(e.target.value)}
                options={servers.map((s) => ({ value: s.address, label: `${s.name} (${s.address})` }))}
                style={{ minWidth: 230 }}
              />
            </Field>
            <Field label={t("multiplayer.pick_instance")}>
              <Select
                value={instanceId}
                onChange={(e) => setInstanceId(e.target.value)}
                options={(instances.data ?? []).map((i) => ({
                  value: i.id,
                  label: `${i.name} — ${i.mc_version} (${i.loader})`,
                }))}
                style={{ minWidth: 230 }}
              />
            </Field>
            <div style={{ paddingBottom: 12 }}>
              <Button variant="primary" busy={busy} disabled={!targetServer || !instanceId} onClick={() => void quickJoin()} icon={<PlayOutlineIcon size={15} />}>
                {t("multiplayer.join_btn")}
              </Button>
            </div>
          </div>
        )}
        <div className="col" style={{ gap: 6 }}>
          <Note tone="info">{t("multiplayer.join_note")}</Note>
          <Note tone="warn">{t("multiplayer.online_note")}</Note>
          <Note tone="info">{t("multiplayer.eula_note")}</Note>
          {joinError && <ErrorBox error={joinError} onRetry={() => setJoinError(null)} />}
          {joinedNote && (
            <Note tone="ok">
              {joinedNote}{" "}
              <a href="#/play" onClick={() => navigate("/play")}>
                {t("home.open_play")}
              </a>
            </Note>
          )}
        </div>
      </Card>

      <div className="row muted" style={{ fontSize: 12 }}>
        <Badge tone="muted">--server --port</Badge>
        <span>{t("multiplayer.join_note")}</span>
      </div>
    </div>
  );
}

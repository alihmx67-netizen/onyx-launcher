import { useState } from "react";
import { Button, Card, Field, Note, TextArea } from "./ui";
import { useT } from "../i18n";
import { api } from "../lib/api";
import { useInvoke } from "../lib/hooks";
import { useToasts } from "../store/toasts";

/**
 * Sign-in with the official Minecraft launcher application (login.live.com):
 * the launcher opens the Microsoft page, the player signs in and pastes back
 * the code (or the whole redirect URL). Works without any Entra registration.
 */
export function LauncherSignInCard() {
  const t = useT();
  const toast = useToasts((s) => s.push);
  const accounts = useInvoke(() => api.accountsList(), []);
  const [verifier, setVerifier] = useState<string | null>(null);
  const [pasted, setPasted] = useState("");
  const [busy, setBusy] = useState(false);
  const [done, setDone] = useState<string | null>(null);

  const start = async () => {
    setBusy(true);
    try {
      const r = await api.msLiveAuthStart();
      setVerifier(r.verifier);
      toast(t("account.live_opened"), "info");
    } catch (e) {
      toast(typeof e === "string" ? e : String(e), "danger");
    } finally {
      setBusy(false);
    }
  };

  const finish = async () => {
    if (!verifier) return;
    setBusy(true);
    try {
      const r = await api.msLiveAuthFinish(pasted, verifier);
      setDone(r.name);
      toast(t("account.live_done", { n: r.name }), "ok");
      setPasted("");
      setVerifier(null);
      accounts.reload();
    } catch (e) {
      toast(typeof e === "string" ? e : String(e), "danger");
    } finally {
      setBusy(false);
    }
  };

  const active = (accounts.data ?? []).find((a) => a.active && a.kind === "microsoft") ?? null;

  return (
    <Card>
      <h3>{t("account.live_title")}</h3>
      <p className="muted" style={{ fontSize: 13 }}>{t("account.live_desc")}</p>
      <p className="muted" style={{ fontSize: 12, display: "flex", gap: 6, alignItems: "center", flexWrap: "wrap" }}>
        <span>{t("account.live_client_id")}</span>
        <code dir="ltr" style={{ fontFamily: "monospace", fontSize: 12 }}>00000000402b5328</code>
      </p>
      {done && <Note tone="ok">{t("account.live_done", { n: done })}</Note>}
      {active && !done && <Note tone="info">{t("account.live_active", { n: active.name })}</Note>}
      <div className="row" style={{ gap: 8 }}>
        <Button variant="primary" busy={busy} onClick={() => void start()}>
          {t("account.live_start")}
        </Button>
      </div>
      {verifier && (
        <Field label={t("account.live_paste")} hint={t("account.live_paste_hint")}>
          <TextArea value={pasted} onChange={(e) => setPasted(e.target.value)} dir="ltr" rows={3} />
          <div className="row" style={{ marginTop: 8 }}>
            <Button busy={busy} disabled={!pasted.trim()} onClick={() => void finish()}>
              {t("account.live_finish")}
            </Button>
            <Button variant="ghost" onClick={() => setVerifier(null)}>
              {t("common.cancel")}
            </Button>
          </div>
        </Field>
      )}
    </Card>
  );
}

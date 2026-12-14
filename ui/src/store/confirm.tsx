import { useEffect, useState } from "react";
import { create } from "zustand";
import { Button, Modal } from "../components/ui";
import { useT } from "../i18n";

export interface ConfirmOptions {
  title: string;
  body?: string;
  confirmLabel?: string;
  cancelLabel?: string;
  danger?: boolean;
}

interface ConfirmState extends ConfirmOptions {
  resolve: (ok: boolean) => void;
}

interface ConfirmStore {
  current: ConfirmState | null;
  confirm: (o: ConfirmOptions) => Promise<boolean>;
  close: (ok: boolean) => void;
}

export const useConfirm = create<ConfirmStore>()((set, get) => ({
  current: null,
  confirm: (o) => new Promise<boolean>((resolve) => set({ current: { ...o, resolve } })),
  close: (ok) => {
    get().current?.resolve(ok);
    set({ current: null });
  },
}));

/** In-app replacement for window.confirm(): `if (await confirmDialog({...})) …` */
export function confirmDialog(o: ConfirmOptions): Promise<boolean> {
  return useConfirm.getState().confirm(o);
}

/** Renders the pending confirmation as a styled modal (mounted once by <App/>). */
export function ConfirmHost() {
  const t = useT();
  const current = useConfirm((s) => s.current);
  // keep the dialog mounted during the fade-out
  const [last, setLast] = useState<ConfirmState | null>(null);
  useEffect(() => {
    if (current) setLast(current);
  }, [current]);

  if (!current && !last) return null;
  const item = current ?? last!;
  return (
    <Modal open={Boolean(current)} onClose={() => useConfirm.getState().close(false)} title={item.title} width={440}>
      {item.body && <p className="confirm-body">{item.body}</p>}
      <div className="modal-actions">
        <Button onClick={() => useConfirm.getState().close(false)}>{item.cancelLabel ?? t("common.cancel")}</Button>
        <Button variant={item.danger ? "danger" : "primary"} onClick={() => useConfirm.getState().close(true)}>
          {item.confirmLabel ?? t("common.confirm")}
        </Button>
      </div>
    </Modal>
  );
}

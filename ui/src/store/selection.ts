import { useEffect } from "react";
import { create } from "zustand";
import type { Account, Instance } from "../lib/types";

/** The instance / account the user currently plays with (shared by Home and Play). */
interface SelectionState {
  instanceId: string;
  accountId: string;
  setInstance: (id: string) => void;
  setAccount: (id: string) => void;
}

export const useSelection = create<SelectionState>()((set) => ({
  instanceId: "",
  accountId: "",
  setInstance: (instanceId) => set({ instanceId }),
  setAccount: (accountId) => set({ accountId }),
}));

/** Most recently played instance, falling back to the first one. */
export function pickDefaultInstance(list: Instance[]): string {
  const sorted = [...list].sort((a, b) => (b.last_played ?? "").localeCompare(a.last_played ?? ""));
  return sorted[0]?.id ?? "";
}

/** Keeps the selection valid whenever the lists (re)load. */
export function ensureSelection(instances: Instance[] | null, accounts: Account[] | null): void {
  const sel = useSelection.getState();
  if (instances && instances.length > 0 && !instances.some((i) => i.id === sel.instanceId)) {
    sel.setInstance(pickDefaultInstance(instances));
  }
  if (accounts && accounts.length > 0 && !accounts.some((a) => a.id === sel.accountId)) {
    sel.setAccount((accounts.find((a) => a.active) ?? accounts[0]).id);
  }
}

export function useEnsureSelection(instances: Instance[] | null, accounts: Account[] | null): void {
  useEffect(() => {
    ensureSelection(instances, accounts);
  }, [instances, accounts]);
}

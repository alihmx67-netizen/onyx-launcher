import { create } from "zustand";

export interface Route {
  path: string;
  params: Record<string, string>;
}

interface RouterState extends Route {
  navigate: (path: string, params?: Record<string, string>) => void;
  syncFromHash: () => void;
}

export function parseHash(): Route {
  const raw = window.location.hash.replace(/^#/, "") || "/home";
  const [pathPart, qs] = raw.split("?");
  const params: Record<string, string> = {};
  new URLSearchParams(qs ?? "").forEach((v, k) => {
    params[k] = v;
  });
  const path = ("/" + pathPart.replace(/^\/+|\/+$/g, "")).replace(/\/+$/, "/");
  return { path: path === "/" ? "/home" : path, params };
}

export const useRouter = create<RouterState>()((set) => ({
  ...parseHash(),
  navigate: (path, params) => {
    const search = params && Object.keys(params).length > 0 ? "?" + new URLSearchParams(params).toString() : "";
    window.location.hash = "#" + path + search;
    // hashchange also fires; set immediately for snappy UI
    set(parseHash());
  },
  syncFromHash: () => set(parseHash()),
}));

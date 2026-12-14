import { useMemo } from "react";
import type { Lang } from "../lib/types";
import { useSettings } from "../store/settings";
import { ar } from "./ar";
import type { DictKey } from "./ar";
import { en } from "./en";

export type { DictKey };

const dicts: Record<Lang, Record<string, string>> = { ar, en };

export type TFn = (key: DictKey, vars?: Record<string, string | number>) => string;

export function tFor(lang: Lang): TFn {
  return (key: DictKey, vars?: Record<string, string | number>) => {
    let s = dicts[lang][key] ?? String(key);
    if (vars) {
      for (const [name, value] of Object.entries(vars)) {
        s = s.replaceAll(`{${name}}`, String(value));
      }
    }
    return s;
  };
}

/** Reactive translator bound to the current UI language. */
export function useT(): TFn {
  const lang = useSettings((s) => s.lang);
  return useMemo(() => tFor(lang), [lang]);
}

export function isRtl(lang: Lang): boolean {
  return lang === "ar";
}

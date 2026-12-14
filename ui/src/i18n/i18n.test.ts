import { describe, expect, it } from "vitest";
import { ar } from "./ar";
import { en } from "./en";

const arKeys = Object.keys(ar).sort();
const enKeys = Object.keys(en).sort();
const arDict = ar as unknown as Record<string, string>;
const enDict = en as unknown as Record<string, string>;

describe("i18n dictionaries", () => {
  it("ar and en expose identical key sets", () => {
    expect(enKeys).toEqual(arKeys);
  });

  it("has no empty or placeholder values", () => {
    for (const [k, v] of [...Object.entries(arDict), ...Object.entries(enDict)]) {
      expect(String(v).trim().length, `key ${k} must not be empty`).toBeGreaterThan(0);
      expect(String(v), `key ${k} must not contain TODO`).not.toMatch(/TODO/i);
    }
  });

  it("arabic dict actually contains arabic script, english dict does not", () => {
    const arabicRe = /[\u0600-\u06FF]/;
    expect(arabicRe.test(arDict["nav.home"])).toBe(true);
    expect(arabicRe.test(enDict["nav.home"])).toBe(false);
  });

  it("interpolation placeholders are declared on both sides when used", () => {
    for (const key of arKeys) {
      const a = arDict[key];
      const e = enDict[key];
      const pa = (a.match(/\{[a-z]+\}/g) ?? []).sort();
      const pe = (e.match(/\{[a-z]+\}/g) ?? []).sort();
      expect(pe, `placeholders of ${key}`).toEqual(pa);
    }
  });
});

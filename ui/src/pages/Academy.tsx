import { useMemo, useState } from "react";
import { Badge, Button, Card, EmptyState, Note, PageHeader } from "../components/ui";
import { AcademyIcon, BackIcon, SearchIcon } from "../components/icons";
import { useT } from "../i18n";
import { LESSONS } from "./academyData";
import { useRouter } from "../router";
import { useSettings } from "../store/settings";

export default function Academy() {
  const t = useT();
  const uiLang = useSettings((s) => s.lang);
  const { navigate } = useRouter();

  const [openId, setOpenId] = useState<string | null>(LESSONS[0]?.id ?? null);
  const [lessonLang, setLessonLang] = useState<"ar" | "en">("ar");
  const [query, setQuery] = useState("");

  const q = query.trim().toLowerCase();
  const filtered = useMemo(
    () =>
      LESSONS.filter(
        (l) =>
          !q ||
          l.title.ar.toLowerCase().includes(q) ||
          l.title.en.toLowerCase().includes(q) ||
          l.summary.ar.toLowerCase().includes(q) ||
          l.summary.en.toLowerCase().includes(q),
      ),
    [q],
  );

  const idx = LESSONS.findIndex((l) => l.id === openId);
  const lesson = idx >= 0 ? LESSONS[idx] : null;

  const contentLang = lessonLang;

  return (
    <div className="page">
      <PageHeader title={t("nav.academy")} subtitle={t("sub.academy")} />

      <Card>
        <div className="toolbar">
          <div className="toolbar" style={{ flex: 1, minWidth: 220 }}>
            <SearchIcon size={16} />
            <input className="input" placeholder={t("academy.search_hint")} value={query} onChange={(e) => setQuery(e.target.value)} />
          </div>
          <button className={`chip ${lessonLang === "ar" ? "on" : ""}`} onClick={() => setLessonLang("ar")}>
            العربية
          </button>
          <button className={`chip ${lessonLang === "en" ? "on" : ""}`} onClick={() => setLessonLang("en")}>
            English
          </button>
        </div>
      </Card>

      {filtered.length === 0 ? (
        <EmptyState icon={<AcademyIcon size={30} />} title={t("academy.no_results")} />
      ) : (
        <div className="col" style={{ gap: 8 }}>
          <h3>{t("academy.list_title")}</h3>
          {filtered.map((l) => {
            const i = LESSONS.findIndex((x) => x.id === l.id);
            const on = l.id === openId;
            return (
              <Card key={l.id} className="hover" onClick={() => setOpenId(l.id)}>
                <div className="row" style={{ justifyContent: "space-between" }}>
                  <div className="row" style={{ gap: 10 }}>
                    <Badge tone={on ? "primary" : "muted"}>{t("academy.lesson_position", { n: i + 1, t: LESSONS.length })}</Badge>
                    <strong>{l.title[contentLang]}</strong>
                  </div>
                  <div className="row" style={{ gap: 8 }}>
                    <Badge tone="accent">{l.level[contentLang]}</Badge>
                    <span className="muted" style={{ fontSize: 11.5 }}>{t("academy.minutes", { n: l.minutes })}</span>
                  </div>
                </div>
                <p className="muted" style={{ fontSize: 12.5, margin: "4px 0 0" }}>{l.summary[contentLang]}</p>
              </Card>
            );
          })}
        </div>
      )}

      {lesson && (
        <Card>
          <div className="row" style={{ justifyContent: "space-between", alignItems: "flex-start" }}>
            <div>
              <h3>
                {t("academy.lesson_position", { n: idx + 1, t: LESSONS.length })} · {lesson.title[contentLang]}
              </h3>
              <p className="muted" style={{ fontSize: 13 }}>{lesson.summary[contentLang]}</p>
            </div>
            <Button size="sm" onClick={() => setLessonLang(contentLang === "ar" ? "en" : "ar")}>
              {contentLang === "ar" ? t("academy.lesson_in_en") : t("academy.lesson_in_ar")}
            </Button>
          </div>

          <hr className="divider" />
          <h4>{t("academy.explanation")}</h4>
          <p className="lesson-body">{lesson.explanation[contentLang]}</p>

          <h4>{t("academy.code")}</h4>
          <pre className="code-block">{lesson.code}</pre>

          <h4>{t("academy.expected")}</h4>
          <Note tone="ok">{lesson.expected[contentLang]}</Note>

          <h4>{t("academy.mistakes")}</h4>
          <ul className="suggestions muted">
            {lesson.mistakes.map((m, i) => (
              <li key={i}>{m[contentLang]}</li>
            ))}
          </ul>

          <div className="row" style={{ justifyContent: "space-between", marginTop: 12 }}>
            <Button
              size="sm"
              disabled={idx <= 0}
              onClick={() => setOpenId(LESSONS[idx - 1].id)}
              icon={<BackIcon size={14} />}
            >
              {t("academy.prev")}
            </Button>
            <Button variant="primary" size="sm" onClick={() => navigate("/modcreator")}>
              {t("academy.try_it")}
            </Button>
            <Button size="sm" disabled={idx >= LESSONS.length - 1} onClick={() => setOpenId(LESSONS[idx + 1].id)}>
              {t("academy.next")}
            </Button>
          </div>
        </Card>
      )}

      {uiLang === "ar" && lessonLang === "en" && (
        <Note tone="info">{t("academy.lesson_in_ar")}</Note>
      )}
    </div>
  );
}

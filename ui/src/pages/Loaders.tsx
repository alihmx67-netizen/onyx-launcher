import { Badge, Button, Card, PageHeader } from "../components/ui";
import { PlayOutlineIcon } from "../components/icons";
import { useT } from "../i18n";
import { useRouter } from "../router";
import type { DictKey } from "../i18n";

interface LoaderCardDef {
  id: string;
  descKey: DictKey;
  available: boolean;
  optional?: boolean;
}

const CARDS: LoaderCardDef[] = [
  { id: "Fabric", descKey: "loaders.fabric_desc", available: true },
  { id: "Vanilla", descKey: "loaders.vanilla_desc", available: true },
  { id: "Forge", descKey: "loaders.forge_desc", available: false },
  { id: "NeoForge", descKey: "loaders.neoforge_desc", available: false },
  { id: "Quilt", descKey: "loaders.quilt_desc", available: false },
];

export default function Loaders() {
  const t = useT();
  const { navigate } = useRouter();

  return (
    <div className="page">
      <PageHeader title={t("nav.loaders")} subtitle={t("sub.loaders")} />

      <Card>
        <h3>{t("loaders.status_title")}</h3>
        <p className="muted">{t("loaders.fabric_ready")}</p>
      </Card>

      <div className="grid">
        {CARDS.map((c) => (
          <Card key={c.id} className="hover">
            <div className="row" style={{ justifyContent: "space-between" }}>
              <strong style={{ fontSize: 16 }}>{c.id}</strong>
              <div className="row" style={{ gap: 6 }}>
                {c.optional && <Badge tone="info">{t("loaders.optional_badge")}</Badge>}
                {c.available ? (
                  <Badge tone="ok">{t("loaders.available")}</Badge>
                ) : (
                  <Badge tone="warn">{t("loaders.coming_soon")}</Badge>
                )}
              </div>
            </div>
            <p className="muted" style={{ fontSize: 13 }}>{t(c.descKey)}</p>
          </Card>
        ))}
      </div>

      <Card>
        <h3>{t("loaders.how_title")}</h3>
        <p className="muted">{t("loaders.how_body")}</p>
        <div className="row">
          <Button variant="primary" onClick={() => navigate("/instances")} icon={<PlayOutlineIcon size={15} />}>
            {t("loaders.cta_create")}
          </Button>
          <Button onClick={() => navigate("/modcreator")}>{t("loaders.sdk_note")}</Button>
        </div>
      </Card>
    </div>
  );
}

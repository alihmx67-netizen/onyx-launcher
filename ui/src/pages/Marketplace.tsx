import { useEffect, useMemo, useState } from "react";
import { Badge, Button, Card, EmptyState, ErrorBox, Modal, Note, PageHeader, Spinner } from "../components/ui";
import { MarketplaceIcon } from "../components/icons";
import { useT } from "../i18n";
import { api } from "../lib/api";
import { errMsg, useInvoke } from "../lib/hooks";
import type { StoreProduct } from "../lib/types";
import { formatDate, formatNumber } from "../lib/utils";
import { useSettings } from "../store/settings";

export default function Marketplace() {
  const t = useT();
  const lang = useSettings((s) => s.lang);
  const status = useInvoke(() => api.storeStatus(), []);

  const [category, setCategory] = useState("");
  const [page, setPage] = useState(1);
  const [products, setProducts] = useState<StoreProduct[] | null>(null);
  const [total, setTotal] = useState(0);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [detail, setDetail] = useState<StoreProduct | null>(null);

  const fetchProducts = async (cat: string, p: number) => {
    setLoading(true);
    setError(null);
    try {
      const r = await api.storeProducts(cat, p);
      setProducts(r.items ?? []);
      setTotal(r.total ?? 0);
    } catch (e) {
      setError(errMsg(e));
      setProducts(null);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    if (status.data?.configured) void fetchProducts(category, page);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [status.data?.configured, category, page]);

  const categories = useMemo(() => {
    const set = new Set<string>();
    for (const p of products ?? []) if (p.category) set.add(p.category);
    return [...set];
  }, [products]);

  if (status.loading) {
    return (
      <div className="page">
        <PageHeader title={t("nav.marketplace")} subtitle={t("sub.marketplace")} />
        <div className="page-loading">
          <Spinner size={22} />
        </div>
      </div>
    );
  }

  if (status.error) {
    return (
      <div className="page">
        <PageHeader title={t("nav.marketplace")} subtitle={t("sub.marketplace")} />
        <ErrorBox error={status.error} onRetry={status.reload} />
      </div>
    );
  }

  if (!status.data?.configured) {
    return (
      <div className="page">
        <PageHeader title={t("nav.marketplace")} subtitle={t("sub.marketplace")} />
        <Card className="setup">
          <div className="setup-head">
            <MarketplaceIcon size={20} />
            <Badge tone="warn">{t("common.setup_needed")}</Badge>
          </div>
          <h3>{t("marketplace.not_configured_title")}</h3>
          <p className="muted">{t("marketplace.not_configured_body")}</p>
          <p style={{ marginBottom: 4 }}>
            <strong>{t("marketplace.env_example")}</strong>
          </p>
          <pre dir="ltr">{`$env:ONYX_STORE_BASE_URL = "https://store.example.com"
# ثم أعد تشغيل ONYX Launcher`}</pre>
        </Card>
      </div>
    );
  }

  return (
    <div className="page">
      <PageHeader title={t("nav.marketplace")} subtitle={t("sub.marketplace")} />
      <Note tone="ok">{t("marketplace.status_ready", { url: status.data.base_url ?? "?" })}</Note>

      <Card>
        <div className="toolbar">
          <span className="muted" style={{ fontSize: 12.5 }}>{t("marketplace.category_filter")}:</span>
          <button className={`chip ${category === "" ? "on" : ""}`} onClick={() => { setCategory(""); setPage(1); }}>
            {t("marketplace.category_all")}
          </button>
          {categories.map((c) => (
            <button key={c} className={`chip ${category === c ? "on" : ""}`} onClick={() => { setCategory(c); setPage(1); }}>
              {c}
            </button>
          ))}
        </div>
      </Card>

      {error ? (
        <ErrorBox error={error} onRetry={() => void fetchProducts(category, page)} />
      ) : loading ? (
        <div className="page-loading">
          <Spinner size={22} />
        </div>
      ) : (products ?? []).length === 0 ? (
        <EmptyState icon={<MarketplaceIcon size={30} />} title={t("marketplace.no_products")} />
      ) : (
        <>
          <div className="row muted" style={{ fontSize: 12.5, justifyContent: "space-between" }}>
            <span>{t("modrinth.total_results", { n: formatNumber(total, lang) })}</span>
            <span>{t("marketplace.page_info", { p: page })}</span>
          </div>
          <div className="grid">
            {(products ?? []).map((p) => (
              <Card key={p.id} className="hover" onClick={() => setDetail(p)}>
                {p.image_url ? (
                  <img
                    src={p.image_url}
                    alt=""
                    style={{ width: "100%", height: 130, objectFit: "cover", borderRadius: 10, border: "1px solid var(--border)" }}
                    onError={(e) => {
                      (e.target as HTMLImageElement).style.display = "none";
                    }}
                  />
                ) : null}
                <div className="row" style={{ justifyContent: "space-between", marginTop: 8 }}>
                  <strong>{p.title}</strong>
                  {p.featured && <Badge tone="warn">{t("marketplace.featured_badge")}</Badge>}
                </div>
                <p className="muted" style={{ fontSize: 12.5, display: "-webkit-box", WebkitLineClamp: 2, WebkitBoxOrient: "vertical", overflow: "hidden" }}>
                  {p.description}
                </p>
                <div className="row" style={{ justifyContent: "space-between" }}>
                  <Badge tone="primary">
                    {String(p.price)} {p.currency}
                  </Badge>
                  <span className="muted" style={{ fontSize: 11.5 }}>{t("marketplace.author_by", { a: p.author })}</span>
                </div>
              </Card>
            ))}
          </div>
          <div className="row" style={{ justifyContent: "center", gap: 10 }}>
            <Button size="sm" disabled={page <= 1} onClick={() => setPage((p) => p - 1)}>
              {t("common.prev")}
            </Button>
            <span className="muted" style={{ fontSize: 12.5 }}>{t("marketplace.page_info", { p: page })}</span>
            <Button size="sm" disabled={(products ?? []).length === 0 || page * 20 >= total} onClick={() => setPage((p) => p + 1)}>
              {t("common.next")}
            </Button>
          </div>
        </>
      )}

      {detail && (
        <Modal open onClose={() => setDetail(null)} title={detail.title} width={560}>
          {detail.image_url && (
            <img src={detail.image_url} alt="" style={{ width: "100%", maxHeight: 220, objectFit: "cover", borderRadius: 10 }} onError={(e) => { (e.target as HTMLImageElement).style.display = "none"; }} />
          )}
          <p>{detail.description}</p>
          <div className="kv"><span className="kv-k">{t("marketplace.price_label")}</span><span className="kv-v"><Badge tone="primary">{String(detail.price)} {detail.currency}</Badge></span></div>
          <div className="kv"><span className="kv-k">{t("common.author")}</span><span className="kv-v">{detail.author}</span></div>
          <div className="kv"><span className="kv-k">{t("common.type")}</span><span className="kv-v">{detail.category}</span></div>
          <div className="kv"><span className="kv-k">{t("marketplace.updated_at")}</span><span className="kv-v">{formatDate(detail.updated_at, lang)}</span></div>
          <Note tone="info">{t("marketplace.purchase_note")}</Note>
        </Modal>
      )}
    </div>
  );
}

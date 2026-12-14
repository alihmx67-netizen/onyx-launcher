import {
  useEffect,
  useState,
  type ButtonHTMLAttributes,
  type CSSProperties,
  type InputHTMLAttributes,
  type ReactNode,
  type SelectHTMLAttributes,
  type TextareaHTMLAttributes,
} from "react";
import { useT } from "../i18n";
import { isPreviewError, useClickOutside, useEscape } from "../lib/hooks";
import { copyText } from "../lib/utils";
import { AlertIcon, CheckIcon, ChevronDownIcon, CopyIcon, InfoIcon, MoreIcon, XIcon } from "./icons";

// ────────────────────────────── Spinner / Skeleton ──────────────────────────────
export function Spinner({ size = 18, className }: { size?: number; className?: string }) {
  return <span className={`spinner ${className ?? ""}`} style={{ width: size, height: size }} aria-label="loading" />;
}

export function Skeleton({ width = "100%", height = 14, radius = 8, style }: { width?: string | number; height?: number; radius?: number; style?: CSSProperties }) {
  return <span className="skeleton" style={{ width, height, borderRadius: radius, display: "block", ...style }} />;
}

// ────────────────────────────── Button ──────────────────────────────
type BtnVariant = "primary" | "ghost" | "soft" | "danger" | "accent";
interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: BtnVariant;
  size?: "sm" | "md" | "lg" | "hero";
  busy?: boolean;
  icon?: ReactNode;
}

export function Button({ variant = "soft", size = "md", busy, icon, children, className, disabled, ...rest }: ButtonProps) {
  return (
    <button
      type="button"
      className={`btn btn-${variant} btn-${size} ${className ?? ""}`}
      disabled={disabled || busy}
      {...rest}
    >
      {busy ? <Spinner size={15} /> : icon}
      {children}
    </button>
  );
}

export function IconBtn({
  title,
  children,
  className,
  ...rest
}: ButtonHTMLAttributes<HTMLButtonElement> & { children: ReactNode }) {
  return (
    <button type="button" className={`btn btn-soft btn-icon ${className ?? ""}`} title={title} aria-label={title} {...rest}>
      {children}
    </button>
  );
}

// ────────────────────────────── Badge ──────────────────────────────
export type Tone = "muted" | "primary" | "accent" | "ok" | "warn" | "danger" | "info";

export function Badge({ tone = "muted", children, className }: { tone?: Tone; children: ReactNode; className?: string }) {
  return <span className={`badge badge-${tone} ${className ?? ""}`}>{children}</span>;
}

// ────────────────────────────── Error box / inline note ──────────────────────────────
export function ErrorBox({ error, onRetry, title }: { error: string | null; onRetry?: () => void; title?: string }) {
  const t = useT();
  if (!error) return null;
  if (isPreviewError(error)) {
    return (
      <div className="note note-muted" role="note">
        <InfoIcon size={15} />
        <span>{t("common.preview_unavailable")}</span>
      </div>
    );
  }
  return (
    <div className="errbox" role="alert">
      <div className="errbox-head">
        <AlertIcon size={16} />
        <strong>{title ?? t("common.error")}</strong>
      </div>
      <p className="errbox-msg">{error}</p>
      <p className="errbox-hint">{t("common.retry_hint")}</p>
      {onRetry && (
        <Button size="sm" onClick={onRetry}>
          {t("common.retry")}
        </Button>
      )}
    </div>
  );
}

export function Note({ tone = "info", children, className }: { tone?: Tone; children: ReactNode; className?: string }) {
  if (!children) return null;
  return (
    <div className={`note note-${tone} ${className ?? ""}`}>
      {tone === "ok" ? <CheckIcon size={14} /> : tone === "muted" ? <InfoIcon size={14} /> : <AlertIcon size={14} />}
      <span>{children}</span>
    </div>
  );
}

// ────────────────────────────── Modal ──────────────────────────────
export function Modal({
  open,
  onClose,
  title,
  subtitle,
  children,
  width,
}: {
  open: boolean;
  onClose: () => void;
  title: string;
  subtitle?: string;
  children: ReactNode;
  width?: number;
}) {
  const t = useT();
  useEscape(open ? onClose : null);
  if (!open) return null;
  return (
    <div className="modal-overlay" onMouseDown={(e) => e.target === e.currentTarget && onClose()}>
      <div className="modal" style={width ? { width: `min(${width}px, 100%)` } : undefined} role="dialog" aria-modal="true">
        <div className="modal-head">
          <div>
            <h3>{title}</h3>
            {subtitle && <p className="muted modal-sub">{subtitle}</p>}
          </div>
          <IconBtn title={t("common.close")} onClick={onClose} className="btn-ghost">
            <XIcon size={16} />
          </IconBtn>
        </div>
        <div className="modal-body">{children}</div>
      </div>
    </div>
  );
}

// ────────────────────────────── Page header / section title ──────────────────────────────
export function PageHeader({ title, subtitle, actions }: { title: ReactNode; subtitle?: ReactNode; actions?: ReactNode }) {
  return (
    <header className="page-header">
      <div className="page-header-text">
        <h1>{title}</h1>
        {subtitle && <p className="page-sub">{subtitle}</p>}
      </div>
      {actions && <div className="page-actions">{actions}</div>}
    </header>
  );
}

export function SectionTitle({ title, hint, action }: { title: ReactNode; hint?: ReactNode; action?: ReactNode }) {
  return (
    <div className="section-title">
      <div className="section-title-text">
        <h3>{title}</h3>
        {hint && <span className="muted">{hint}</span>}
      </div>
      {action}
    </div>
  );
}

// ────────────────────────────── Form fields ──────────────────────────────
export function Field({ label, hint, children, className }: { label: string; hint?: ReactNode; children: ReactNode; className?: string }) {
  return (
    <label className={`field ${className ?? ""}`}>
      <span className="field-label">{label}</span>
      {children}
      {hint && <span className="field-hint">{hint}</span>}
    </label>
  );
}

export function TextInput(props: InputHTMLAttributes<HTMLInputElement>) {
  const { className, ...rest } = props;
  return <input className={`input ${className ?? ""}`} {...rest} />;
}

export function TextArea(props: TextareaHTMLAttributes<HTMLTextAreaElement>) {
  const { className, ...rest } = props;
  return <textarea className={`input ${className ?? ""}`} rows={3} {...rest} />;
}

export function Select({
  options,
  placeholder,
  className,
  ...rest
}: SelectHTMLAttributes<HTMLSelectElement> & {
  options: Array<{ value: string; label: string; disabled?: boolean }>;
  placeholder?: string;
}) {
  return (
    <span className={`select-wrap ${className ?? ""}`}>
      <select className="input select" {...rest}>
        {placeholder !== undefined && <option value="">{placeholder}</option>}
        {options.map((o) => (
          <option key={o.value} value={o.value} disabled={o.disabled}>
            {o.label}
          </option>
        ))}
      </select>
      <ChevronDownIcon size={14} className="select-chevron" />
    </span>
  );
}

export function Toggle({ checked, onChange, label, disabled }: { checked: boolean; onChange: (v: boolean) => void; label?: ReactNode; disabled?: boolean }) {
  return (
    <button
      type="button"
      className="toggle-row"
      onClick={() => onChange(!checked)}
      role="switch"
      aria-checked={checked}
      disabled={disabled}
    >
      <span className={`toggle ${checked ? "on" : ""}`} />
      {label && <span>{label}</span>}
    </button>
  );
}

/** Range input with a value read-out. Changes are reported through `onChange`. */
export function Slider({
  value,
  min,
  max,
  step,
  onChange,
  onCommit,
  label,
  display,
  disabled,
}: {
  value: number;
  min: number;
  max: number;
  step: number;
  onChange: (v: number) => void;
  onCommit?: (v: number) => void;
  label?: ReactNode;
  display?: string;
  disabled?: boolean;
}) {
  const pct = ((value - min) / (max - min)) * 100;
  return (
    <label className="slider">
      {label && <span className="slider-label">{label}</span>}
      <span className="slider-control">
        <input
          type="range"
          min={min}
          max={max}
          step={step}
          value={value}
          disabled={disabled}
          style={{ "--pct": `${pct}%` } as CSSProperties}
          onChange={(e) => onChange(Number(e.target.value))}
          onPointerUp={(e) => onCommit?.(Number((e.target as HTMLInputElement).value))}
          onKeyUp={(e) => onCommit?.(Number((e.target as HTMLInputElement).value))}
        />
        <span className="slider-value mono">{display ?? value}</span>
      </span>
    </label>
  );
}

// ────────────────────────────── Progress ──────────────────────────────
export function ProgressBar({ value, label }: { value?: number | null; label?: ReactNode }) {
  const indeterminate = value == null;
  return (
    <div className={`progress ${indeterminate ? "indeterminate" : ""}`} role="progressbar">
      <i style={indeterminate ? undefined : { width: `${Math.min(100, Math.max(0, value))}%` }} />
      {label && <span className="progress-label">{label}</span>}
    </div>
  );
}

// ────────────────────────────── Card / empty state ──────────────────────────────
export function Card({ children, className, onClick }: { children: ReactNode; className?: string; onClick?: () => void }) {
  return (
    <div className={`card ${onClick ? "hover" : ""} ${className ?? ""}`} onClick={onClick}>
      {children}
    </div>
  );
}

export function EmptyState({ icon, title, children, action }: { icon?: ReactNode; title: string; children?: ReactNode; action?: ReactNode }) {
  return (
    <div className="empty">
      {icon && <div className="empty-icon">{icon}</div>}
      <h3>{title}</h3>
      {children && <p className="muted">{children}</p>}
      {action && <div className="empty-action">{action}</div>}
    </div>
  );
}

export function KV({ k, v, mono }: { k: ReactNode; v: ReactNode; mono?: boolean }) {
  return (
    <div className="kv">
      <span className="kv-k">{k}</span>
      <span className={`kv-v ${mono ? "mono" : ""}`}>{v}</span>
    </div>
  );
}

// ────────────────────────────── Copy button ──────────────────────────────
export function CopyButton({ text, label, size = "sm" }: { text: string; label?: string; size?: "sm" | "md" }) {
  const t = useT();
  const [done, setDone] = useState(false);
  useEffect(() => {
    if (!done) return;
    const id = window.setTimeout(() => setDone(false), 1600);
    return () => window.clearTimeout(id);
  }, [done]);
  return (
    <Button
      size={size}
      variant="ghost"
      onClick={async () => {
        const ok = await copyText(text);
        setDone(ok);
      }}
      icon={done ? <CheckIcon size={14} /> : <CopyIcon size={14} />}
    >
      {done ? t("common.copied") : (label ?? t("common.copy"))}
    </Button>
  );
}

// ────────────────────────────── Chips / tabs ──────────────────────────────
export function Chip({ on, onClick, children }: { on?: boolean; onClick: () => void; children: ReactNode }) {
  return (
    <button type="button" className={`chip ${on ? "on" : ""}`} onClick={onClick} aria-pressed={on}>
      {children}
    </button>
  );
}

export function Tabs({
  tabs,
  active,
  onChange,
  className,
}: {
  tabs: Array<{ id: string; label: ReactNode }>;
  active: string;
  onChange: (id: string) => void;
  className?: string;
}) {
  return (
    <div className={`tabs ${className ?? ""}`} role="tablist">
      {tabs.map((tb) => (
        <button
          key={tb.id}
          type="button"
          role="tab"
          aria-selected={active === tb.id}
          className={`tab ${active === tb.id ? "on" : ""}`}
          onClick={() => onChange(tb.id)}
        >
          {tb.label}
        </button>
      ))}
    </div>
  );
}

// ────────────────────────────── Collapsible (advanced options) ──────────────────────────────
export function Collapsible({
  title,
  hint,
  children,
  defaultOpen = false,
}: {
  title: ReactNode;
  hint?: ReactNode;
  children: ReactNode;
  defaultOpen?: boolean;
}) {
  const [open, setOpen] = useState(defaultOpen);
  return (
    <div className={`collapse ${open ? "open" : ""}`}>
      <button type="button" className="collapse-head" aria-expanded={open} onClick={() => setOpen((o) => !o)}>
        <ChevronDownIcon size={15} className="collapse-chevron" />
        <span>{title}</span>
        {hint && <span className="muted collapse-hint">{hint}</span>}
      </button>
      {open && <div className="collapse-body">{children}</div>}
    </div>
  );
}

// ────────────────────────────── Dropdown menu ──────────────────────────────
export type MenuItem = { label: string; icon?: ReactNode; danger?: boolean; disabled?: boolean; onClick: () => void } | "divider";

export function Menu({ label, items, icon, className }: { label: string; items: MenuItem[]; icon?: ReactNode; className?: string }) {
  const t = useT();
  const [open, setOpen] = useState(false);
  const ref = useClickOutside<HTMLDivElement>(open ? () => setOpen(false) : null);
  useEscape(open ? () => setOpen(false) : null);
  const close = () => setOpen(false);
  return (
    <div className={`menu-wrap ${className ?? ""}`} ref={ref}>
      <IconBtn title={label ?? t("common.actions")} aria-haspopup="menu" aria-expanded={open} onClick={() => setOpen((o) => !o)}>
        {icon ?? <MoreIcon size={16} />}
      </IconBtn>
      {open && (
        <div className="menu" role="menu">
          {items.map((it, i) =>
            it === "divider" ? (
              <div key={i} className="menu-divider" />
            ) : (
              <button
                key={i}
                type="button"
                role="menuitem"
                className={`menu-item ${it.danger ? "danger" : ""}`}
                disabled={it.disabled}
                onClick={() => {
                  close();
                  it.onClick();
                }}
              >
                {it.icon && <span className="menu-ico">{it.icon}</span>}
                <span>{it.label}</span>
              </button>
            ),
          )}
        </div>
      )}
    </div>
  );
}

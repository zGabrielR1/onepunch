import { useEffect, useId, useRef } from "react";
import icons from "../../../contract/icons.json";
import { back } from "../router.mjs";

export const Icon = ({ name, size = 22 }) => (
  <svg className="icon" width={size} height={size} viewBox="0 0 24 24" aria-hidden="true">
    <path d={icons[name]} />
  </svg>
);

/** kind: primary (one per screen), quiet or text */
export const Button = ({ icon, kind = "quiet", children, ...props }) => (
  <button type="button" className={`button ${kind}`} {...props}>
    {icon && <Icon name={icon} size={20} />}
    <span>{children}</span>
  </button>
);

export const LinkButton = ({ to, icon, kind = "quiet", children }) => (
  <a href={`#${to}`} className={`button ${kind}`}>
    {icon && <Icon name={icon} size={20} />}
    <span>{children}</span>
  </a>
);

export const IconButton = ({ icon, label, ...props }) => (
  <button type="button" className="icon-button" aria-label={label} title={label} {...props}>
    <Icon name={icon} />
  </button>
);

/** Screen title. Focus moves here on navigation, so screen readers announce it. */
export function Header({ title, detail, parent, children }) {
  const heading = useRef(null);
  useEffect(() => {
    if (history.state?.index > 0) heading.current.focus({ preventScroll: true });
  }, []);
  return (
    <header className="header">
      {parent && <IconButton icon="back" label="Voltar" onClick={() => back(parent)} />}
      <div className="header-text">
        <h1 ref={heading} tabIndex={-1}>
          {title}
        </h1>
        {detail && <p>{detail}</p>}
      </div>
      {children && <div className="header-actions">{children}</div>}
    </header>
  );
}

export const Section = ({ title, action, children, className = "" }) => (
  <section className={`section ${className}`}>
    {title && (
      <div className="section-title">
        <h2>{title}</h2>
        {action}
      </div>
    )}
    {children}
  </section>
);

export const Empty = ({ title, children }) => (
  <div className="empty">
    <h2>{title}</h2>
    {children}
  </div>
);

/** Fills the detail side of a wide screen while nothing is open. */
export const Hint = ({ children }) => <p className="split-detail split-hint hint">{children}</p>;

export function Sheet({ title, onClose, children, footer, tall = false }) {
  const dialog = useRef(null);
  const name = useId();
  useEffect(() => {
    const element = dialog.current;
    if (!element.open) element.showModal();
    return () => element.close();
  }, []);
  return (
    <dialog
      ref={dialog}
      className={tall ? "sheet tall" : "sheet"}
      aria-labelledby={name}
      onCancel={(event) => {
        event.preventDefault();
        onClose();
      }}
      onClose={() => {
        if (!dialog.current?.open) onClose();
      }}
      onClick={(event) => {
        if (event.target === event.currentTarget) onClose();
      }}
    >
      <div className="sheet-body">
        <div className="sheet-title">
          <h2 id={name}>{title}</h2>
          <IconButton icon="close" label="Fechar" onClick={onClose} />
        </div>
        <div className="sheet-content">{children}</div>
        {footer && <div className="sheet-footer">{footer}</div>}
      </div>
    </dialog>
  );
}

/** A list of actions in a sheet. Falsy entries are skipped. */
export const Menu = ({ title, onClose, actions }) => (
  <Sheet title={title} onClose={onClose}>
    <ul className="menu">
      {actions.filter(Boolean).map(({ icon, label, detail, onSelect, disabled }) => (
        <li key={label}>
          <button
            type="button"
            disabled={disabled}
            onClick={() => {
              onClose();
              onSelect();
            }}
          >
            <Icon name={icon} />
            <span>
              {label}
              {detail && <small>{detail}</small>}
            </span>
          </button>
        </li>
      ))}
    </ul>
  </Sheet>
);

export const Confirm = ({ title, children, action, onConfirm, onClose, cancel = "Voltar" }) => (
  <Sheet
    title={title}
    onClose={onClose}
    footer={
      <>
        <Button onClick={onClose}>{cancel}</Button>
        <Button
          kind="primary"
          onClick={() => {
            onClose();
            onConfirm();
          }}
        >
          {action}
        </Button>
      </>
    }
  >
    <p>{children}</p>
  </Sheet>
);

export function Field({ label, hint, error, children }) {
  const name = useId();
  const about = useId();
  return (
    <div className="field">
      <label htmlFor={name}>{label}</label>
      {children({ id: name, "aria-describedby": hint || error ? about : undefined, "aria-invalid": !!error || undefined })}
      {(error || hint) && (
        <p id={about} className={error ? "problem" : "hint"}>
          {error && <Icon name="alert" size={18} />}
          {error || hint}
        </p>
      )}
    </div>
  );
}

export const Toggle = ({ label, detail, checked, onChange }) => (
  <label className="toggle">
    <span>
      {label}
      {detail && <small>{detail}</small>}
    </span>
    <input type="checkbox" role="switch" checked={checked} onChange={(event) => onChange(event.target.checked)} />
  </label>
);

export const Facts = ({ items }) => (
  <dl className="facts">
    {items.filter(Boolean).map(([label, value]) => (
      <div key={label}>
        <dt>{label}</dt>
        <dd>{value}</dd>
      </div>
    ))}
  </dl>
);

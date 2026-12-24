interface AccessibleSwitchRowProps {
  title: string;
  description: string;
  checked: boolean;
  onToggle: () => void;
}

/**
 * Full-row accessible switch control satisfying WCAG 1.3.1, 1.4.1, 2.5.8, and 4.1.2:
 * - Single focusable `role="switch"` node announcing title, description, and checked state
 * - >= 48px touch height
 * - Pairs visual switch position with explicit "On" / "Off" text cue (non-color indicator)
 */
export function AccessibleSwitchRow({
  title,
  description,
  checked,
  onToggle
}: AccessibleSwitchRowProps) {
  return (
    <button
      type="button"
      role="switch"
      aria-checked={checked}
      className="switch-row"
      onClick={onToggle}
    >
      <span className="switch-row-text">
        <span className="switch-row-title">{title}</span>
        <span className="switch-row-desc">{description}</span>
      </span>
      <span className="switch-indicator" aria-hidden="true">
        <span>{checked ? "On" : "Off"}</span>
        <span className="switch-track">
          <span className="switch-thumb" />
        </span>
      </span>
    </button>
  );
}

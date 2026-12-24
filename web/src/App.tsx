import { useMemo, useState } from "react";
import {
  ALL_THEME_KEYS,
  APP_IDENTITY,
  THEME_TOKENS,
  TreeGrowthEngine
} from "@rootines/domain";
import { AccessibleSwitchRow } from "./components/AccessibleSwitchRow";
import { useTheme } from "./theme/useTheme";

function isRunningStandalone(): boolean {
  if (typeof window === "undefined") return false;
  const nav = window.navigator as Navigator & { standalone?: boolean };
  return (
    window.matchMedia?.("(display-mode: standalone)").matches === true ||
    nav.standalone === true
  );
}

export function App() {
  const { themeKey, tokens, setThemeKey, toggleDark, toggleChristmas } = useTheme();
  const [installDismissed, setInstallDismissed] = useState<boolean>(() =>
    isRunningStandalone()
  );

  const treeState = useMemo(() => TreeGrowthEngine.evaluate(0, 0), []);
  const progressPercent = Math.round(treeState.progressToNextStage * 100);

  return (
    <div className="app-shell">
      <a className="skip-link" href="#main-content">
        Skip to main content
      </a>

      <header className="app-header">
        <div className="app-title-row">
          <h1 className="app-title">{APP_IDENTITY.appName}</h1>
          <span className="status-pill" aria-label={`Active theme: ${tokens.label}`}>
            <span aria-hidden="true">✓</span>
            <span>{tokens.label}</span>
          </span>
        </div>
        <p className="app-tagline">{APP_IDENTITY.tagline}</p>
      </header>

      <main id="main-content" className="app-main">
        {!installDismissed && (
          <section className="install-card" aria-label="Install Rootines">
            <h2 className="card-heading">Keep Rootines on your Home Screen</h2>
            <p className="card-copy">
              Install Rootines as a standalone app (on iPhone/iPad Safari tap{" "}
              <strong>Share → Add to Home Screen</strong>) for full-screen timers and
              durable offline storage.
            </p>
            <div className="install-actions">
              <button
                type="button"
                className="secondary-button"
                onClick={() => setInstallDismissed(true)}
                aria-label="Dismiss install guidance"
              >
                Dismiss
              </button>
            </div>
          </section>
        )}

        <section className="story-card" aria-labelledby="tree-heading">
          <h2 id="tree-heading" className="card-heading">
            Growing Tree — {treeState.stage.title}
          </h2>
          <p className="card-copy">{treeState.stage.subtitle}</p>
          <div
            className="tree-progress-track"
            role="progressbar"
            aria-label="Progress toward next tree stage"
            aria-valuemin={0}
            aria-valuemax={100}
            aria-valuenow={progressPercent}
          >
            <div
              className="tree-progress-fill"
              style={{ width: `${Math.max(progressPercent, 8)}%` }}
            />
          </div>
          <p className="card-copy">
            <strong>{treeState.totalOnTimeCompletions}</strong> on-time stars ·{" "}
            {treeState.remainingToNextStage} more to reach the next stage
          </p>
        </section>

        <section className="story-card" aria-labelledby="themes-heading">
          <h2 id="themes-heading" className="card-heading">
            Storybook Themes
          </h2>
          <p className="card-copy">
            Every theme is verified to WCAG 2.1 Level AA contrast for daylight routines and
            calm bedtime lighting.
          </p>

          <div className="switch-stack">
            <AccessibleSwitchRow
              title="Bedtime Dark"
              description="Warm twilight paper and soft glowing leaves for evening routines."
              checked={tokens.isDark}
              onToggle={toggleDark}
            />
            <AccessibleSwitchRow
              title="Christmas Storybook"
              description="Festive evergreen pine and candle-gold accents."
              checked={tokens.isChristmas}
              onToggle={toggleChristmas}
            />
          </div>

          <div className="choice-grid" role="group" aria-label="Choose a storybook theme">
            {ALL_THEME_KEYS.map((key) => {
              const option = THEME_TOKENS[key];
              const isSelected = key === themeKey;
              return (
                <button
                  key={key}
                  type="button"
                  className="choice-pill"
                  aria-pressed={isSelected}
                  onClick={() => setThemeKey(key)}
                >
                  {isSelected && <span aria-hidden="true">✓</span>}
                  <span>{option.label}</span>
                  {isSelected && <span className="active-tag">Active</span>}
                </button>
              );
            })}
          </div>
        </section>

        <section className="story-card" aria-labelledby="foundation-heading">
          <h2 id="foundation-heading" className="card-heading">
            Phase 1 Foundation Ready
          </h2>
          <ul className="readiness-list">
            <li>
              <strong>App Identity:</strong> {APP_IDENTITY.reverseDnsId}
            </li>
            <li>
              <strong>Offline-First PWA:</strong> Workbox precaching + installable manifest
            </li>
            <li>
              <strong>Supabase Guardrails:</strong> PostgreSQL RLS, monotonic stars &amp;
              live watermarks, and explicit delete tombstones
            </li>
          </ul>
        </section>
      </main>
    </div>
  );
}

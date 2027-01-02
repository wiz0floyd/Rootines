import type { ReactNode } from "react";
import { AccessibleSwitchRow } from "./AccessibleSwitchRow";
import { CurrentStepChoice, type CurrentStepMode } from "./CurrentStepChoice";
import type { DevicePushKind, DevicePushPrefs } from "../pwa/devicePushPreferences";
import { isAnyDevicePushOn } from "../pwa/devicePushPreferences";
import type { PushReminderDeviceState } from "../pwa/pushReminders";

const LEAD_MINUTES = [0, 5, 10, 15, 30];

export interface NotificationSettingsProps {
  chimesEnabled: boolean;
  pushState: PushReminderDeviceState;
  /** Whether this device can show its own notifications, with or without an account. */
  localStep: "available" | "blocked" | "unavailable";
  prefs: DevicePushPrefs;
  busy: boolean;
  testStatus: string | null;
  error: string | null;
  leadMinutes: number;
  scheduled: { id: string; title: string; clock: string }[];
  stepMode: CurrentStepMode;
  mediaSupported: boolean;
  onStepMode(mode: CurrentStepMode): void;
  /** 0 (faintest) to 10, for the Media Player. */
  tickLevel: number;
  onTickLevel(level: number): void;
  onToggleChimes(): void;
  onToggle(kind: DevicePushKind): void;
  onSendTest(): void;
  onLeadChange(minutes: number): void;
  onOpenFamilySync(): void;
}

function SettingsGroup({ id, title, children }: { id: string; title: string; children: ReactNode }) {
  return (
    <section className="settings-group-section" aria-labelledby={id}>
      <h3 id={id} className="settings-group-title">
        {title}
      </h3>
      <div className="settings-group">{children}</div>
    </section>
  );
}

/** Every chime and notification switch for this device, on one screen. */
export function NotificationSettings({
  chimesEnabled,
  pushState,
  localStep,
  prefs,
  busy,
  testStatus,
  error,
  leadMinutes,
  scheduled,
  stepMode,
  mediaSupported,
  onStepMode,
  tickLevel,
  onTickLevel,
  onToggleChimes,
  onToggle,
  onSendTest,
  onLeadChange,
  onOpenFamilySync
}: NotificationSettingsProps) {
  const canPush = pushState === "enabled" || pushState === "ready-off";
  const isBlocked = pushState === "blocked" || localStep === "blocked";
  const showLocalStep = localStep === "available" && !isBlocked && pushState !== "ios-browser";
  const stepChoices: CurrentStepMode[] = [
    "off",
    ...(showLocalStep ? (["notification"] as const) : []),
    ...(mediaSupported ? (["media"] as const) : [])
  ];

  return (
    <div className="form-stack" data-testid={canPush ? "push-state-ready" : undefined}>
      <SettingsGroup id="settings-during-routine" title="During a Routine">
        <AccessibleSwitchRow
          title="Gentle Chimes"
          description="While Rootines is open"
          checked={chimesEnabled}
          onToggle={onToggleChimes}
        />
        {canPush ? (
          <>
            <AccessibleSwitchRow
              title="Follow Other Devices"
              description="Start alert, then silent steps"
              checked={prefs.routineStartAlerts}
              onToggle={() => onToggle("routineStartAlerts")}
            />
            {stepMode !== "media" ? (
              <AccessibleSwitchRow
                title="Step Overtime"
                description="One alert if a step runs over"
                checked={prefs.stepOvertime}
                onToggle={() => onToggle("stepOvertime")}
              />
            ) : null}
          </>
        ) : null}
      </SettingsGroup>

      {stepChoices.length > 1 ? (
        <section className="settings-group-section" aria-labelledby="settings-current-step">
          <h3 id="settings-current-step" className="settings-group-title">
            Show Current Step
          </h3>
          <CurrentStepChoice
            labelledBy="settings-current-step"
            value={stepMode}
            offered={stepChoices}
            onChange={onStepMode}
          />
          {stepMode === "media" ? (
            <div className="settings-group settings-tick">
              <label className="switch-row-title" htmlFor="settings-tick-volume">
                Tick Volume
              </label>
              <span id="settings-tick-note" className="switch-row-desc">
                A soft tick keeps the timer going when locked
              </span>
              <input
                id="settings-tick-volume"
                type="range"
                min="0"
                max="10"
                step="1"
                value={tickLevel}
                aria-describedby="settings-tick-note"
                onChange={(event) => onTickLevel(Number(event.target.value))}
              />
              <div className="switch-row-desc settings-tick-ends" aria-hidden="true">
                <span>Quietest</span>
                <span>Louder</span>
              </div>
            </div>
          ) : null}
        </section>
      ) : null}

      {canPush ? (
        <SettingsGroup id="settings-starting-routine" title="Starting a Routine">
          <AccessibleSwitchRow
            title="Time to Start"
            description="For scheduled routines"
            checked={prefs.startReminders}
            onToggle={() => onToggle("startReminders")}
          />
          {prefs.startReminders ? (
            <div className="settings-group-detail">
              <label className="settings-lead-row">
                <span className="switch-row-title">Remind me</span>
                <select
                  className="text-input"
                  value={leadMinutes}
                  onChange={(event) => onLeadChange(Number(event.target.value))}
                >
                  {LEAD_MINUTES.map((minutes) => (
                    <option key={minutes} value={minutes}>
                      {minutes === 0 ? "At start" : `${minutes} min early`}
                    </option>
                  ))}
                </select>
              </label>
              {scheduled.length > 0 ? (
                <ul className="settings-schedule" aria-label="Scheduled start reminders">
                  {scheduled.map((item) => (
                    <li key={item.id}>
                      <strong>{item.title}</strong> · {item.clock}
                    </li>
                  ))}
                </ul>
              ) : null}
            </div>
          ) : null}
        </SettingsGroup>
      ) : null}

      {isBlocked ? (
        <div
          className="inline-alert inline-alert--error"
          role="alert"
          data-testid="push-state-blocked"
        >
          <span>
            <strong>! Notifications Blocked</strong> — Allow notifications for Rootines in your
            browser or system settings.
          </span>
        </div>
      ) : null}

      {pushState === "local-only" ? (
        <div className="inline-alert" data-testid="push-state-local-only">
          <div className="form-stack">
            <span>
              <strong>Sign in for more</strong> — Overtime, start reminders, and family alerts use
              Family Sync.
            </span>
            <div className="action-row">
              <button type="button" className="secondary-button" onClick={onOpenFamilySync}>
                Open Family Sync
              </button>
            </div>
          </div>
        </div>
      ) : null}

      {pushState === "ios-browser" ? (
        <div className="inline-alert" data-testid="push-state-ios-browser">
          <span>
            <strong>Add to Home Screen First</strong> — On iPhone and iPad, notifications work after
            you tap Share → Add to Home Screen and open Rootines from your Home Screen.
          </span>
        </div>
      ) : null}

      {pushState === "unsupported" ? (
        <div className="inline-alert" data-testid="push-state-unsupported">
          <span>
            <strong>Background Push Unavailable Here</strong> — This browser does not support Web
            Push notifications yet. Gentle chimes still work whenever Rootines is open.
          </span>
        </div>
      ) : null}

      {canPush && isAnyDevicePushOn(prefs) ? (
        <div className="action-row">
          <button type="button" className="secondary-button" disabled={busy} onClick={onSendTest}>
            {busy ? "Sending…" : "Send Test Notification"}
          </button>
        </div>
      ) : null}
      {testStatus ? (
        <div className="inline-alert" role="status">
          <span>✓ {testStatus}</span>
        </div>
      ) : null}
      {error ? (
        <div className="inline-alert inline-alert--error" role="alert">
          <span>! {error}</span>
        </div>
      ) : null}
    </div>
  );
}

import { AccessibleSwitchRow } from "./AccessibleSwitchRow";
import {
  isAnyDevicePushOn,
  type DevicePushKind,
  type DevicePushPrefs
} from "../pwa/devicePushPreferences";

export interface PushAlertSettingsProps {
  prefs: DevicePushPrefs;
  busy: boolean;
  timezone: string;
  testStatus: string | null;
  error: string | null;
  onToggle(kind: DevicePushKind): void;
  onSendTest(): void;
}

/** Per-device push switches shown once this device can receive notifications. */
export function PushAlertSettings({
  prefs,
  busy,
  timezone,
  testStatus,
  error,
  onToggle,
  onSendTest
}: PushAlertSettingsProps) {
  const anyOn = isAnyDevicePushOn(prefs);
  return (
    <div className="form-stack" data-testid={`push-state-${anyOn ? "enabled" : "ready-off"}`}>
      <AccessibleSwitchRow
        title="Background Start Reminders"
        description="Notify this device when it is time to start a scheduled routine, even when Rootines is closed."
        checked={prefs.startReminders}
        onToggle={() => onToggle("startReminders")}
      />
      <AccessibleSwitchRow
        title="When Someone Starts a Routine"
        description="Notify this device when another family member starts a routine."
        checked={prefs.routineStartAlerts}
        onToggle={() => onToggle("routineStartAlerts")}
      />
      {anyOn ? (
        <>
          <div className="parents-sync-status-row">
            <span className="status-pill">
              <span aria-hidden="true">✓</span>
              <span>Active on this device · {timezone}</span>
            </span>
          </div>
          <div className="action-row">
            <button type="button" className="secondary-button" disabled={busy} onClick={onSendTest}>
              {busy ? "Sending…" : "Send Test Notification"}
            </button>
          </div>
        </>
      ) : (
        <div className="parents-sync-status-row">
          <span className="badge-pill">Off on this device</span>
        </div>
      )}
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

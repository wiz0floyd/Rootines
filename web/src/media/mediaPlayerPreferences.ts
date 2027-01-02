/** Kept on this device only, like Show Current Step. */
const MEDIA_PLAYER_KEY = "rootines.mediaPlayer";
/** Step Overtime is off on the server while Media Player is chosen; this remembers the choice. */
const HELD_STEP_OVERTIME_KEY = "rootines.heldStepOvertime";
const TICK_LEVEL_KEY = "rootines.tickLevel";
const DEFAULT_TICK_LEVEL = 5;

function read(key: string): boolean {
  try {
    return window.localStorage.getItem(key) === "true";
  } catch {
    return false;
  }
}

function write(key: string, on: boolean): void {
  try {
    window.localStorage.setItem(key, String(on));
  } catch {
    // Ignore storage quota/privacy mode failures.
  }
}

export const readMediaPlayerOn = () => read(MEDIA_PLAYER_KEY);
export const writeMediaPlayerOn = (on: boolean) => write(MEDIA_PLAYER_KEY, on);
export const readHeldStepOvertime = () => read(HELD_STEP_OVERTIME_KEY);
export const writeHeldStepOvertime = (on: boolean) => write(HELD_STEP_OVERTIME_KEY, on);

export function readTickLevel(): number {
  try {
    const stored = window.localStorage.getItem(TICK_LEVEL_KEY);
    const level = stored === null ? NaN : Number(stored);
    return Number.isInteger(level) && level >= 0 && level <= 10 ? level : DEFAULT_TICK_LEVEL;
  } catch {
    return DEFAULT_TICK_LEVEL;
  }
}

export function writeTickLevel(level: number): void {
  try {
    window.localStorage.setItem(TICK_LEVEL_KEY, String(level));
  } catch {
    // Ignore storage quota/privacy mode failures.
  }
}

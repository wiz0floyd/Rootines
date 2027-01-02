import type { KeyboardEvent } from "react";

export type CurrentStepMode = "off" | "notification" | "media";

const CHOICES: { mode: CurrentStepMode; title: string; description: string }[] = [
  { mode: "off", title: "Off", description: "Nothing when you leave" },
  { mode: "notification", title: "Notification", description: "When you leave Rootines" },
  { mode: "media", title: "Media Player", description: "Pauses other audio" }
];

interface CurrentStepChoiceProps {
  labelledBy: string;
  value: CurrentStepMode;
  offered: CurrentStepMode[];
  onChange(mode: CurrentStepMode): void;
}

/** One radio group: the step is shown one way or not at all. Arrow keys move the choice. */
export function CurrentStepChoice({ labelledBy, value, offered, onChange }: CurrentStepChoiceProps) {
  const choices = CHOICES.filter((choice) => offered.includes(choice.mode));
  const tabStop = offered.includes(value) ? value : "off";

  const handleKeyDown = (event: KeyboardEvent<HTMLButtonElement>, index: number) => {
    const step =
      event.key === "ArrowDown" || event.key === "ArrowRight"
        ? 1
        : event.key === "ArrowUp" || event.key === "ArrowLeft"
          ? -1
          : 0;
    if (!step) return;
    event.preventDefault();
    const nextIndex = (index + step + choices.length) % choices.length;
    (event.currentTarget.parentElement?.children[nextIndex] as HTMLElement | undefined)?.focus();
    onChange(choices[nextIndex]!.mode);
  };

  return (
    <div className="settings-group" role="radiogroup" aria-labelledby={labelledBy}>
      {choices.map((choice, index) => (
        <button
          key={choice.mode}
          type="button"
          role="radio"
          aria-checked={value === choice.mode}
          tabIndex={tabStop === choice.mode ? 0 : -1}
          className="switch-row"
          onClick={() => onChange(choice.mode)}
          onKeyDown={(event) => handleKeyDown(event, index)}
        >
          <span className="switch-row-text">
            <span className="switch-row-title">{choice.title}</span>
            <span className="switch-row-desc">{choice.description}</span>
          </span>
          <span className="settings-radio-dot" aria-hidden="true">
            {value === choice.mode ? "◉" : "○"}
          </span>
        </button>
      ))}
    </div>
  );
}

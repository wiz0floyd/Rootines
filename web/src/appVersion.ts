declare const __APP_VERSION__: string | undefined;

/** Version and commit of this build, so a parent can check that every phone has updated. */
export const APP_VERSION =
  typeof __APP_VERSION__ === "string" ? __APP_VERSION__ : "dev (local)";

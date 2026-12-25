import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import "./styles/tokens.css";
import "./components/shared.css";
import { App } from "./App";
import { initServiceWorkerAutoUpdate } from "./pwa/swUpdater";

initServiceWorkerAutoUpdate();

const rootEl = document.getElementById("root");
if (!rootEl) {
  throw new Error("Rootines mount node #root not found");
}

createRoot(rootEl).render(
  <StrictMode>
    <App />
  </StrictMode>
);

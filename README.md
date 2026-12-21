# assistant-ui / OpenUI mixed-render PoC

This isolated React/Vite PoC tests the package-level composition of assistant-ui `useExternalStoreRuntime`, Streamdown and OpenUI React Lang. It does not connect to CWC HTTP/SSE, Android, a model, or a real CWC message store.

## Reproduce

- Node used for the run: 24.13.1.
- `npm ci` (lockfile included)
- `npm test` (1 file / 2 tests passed)
- `npm run build` (TypeScript + Vite production build passed)

The verified behaviors are limited to static assistant-ui message rendering and mixed Markdown/OpenUI fence segmentation. The report `../agent-c-ui.md` has precise package versions, bundle size and known warnings, API mapping, and unverified behaviors (streaming continuation, tool actions, cancel, history recovery, visual/a11y and real SSE).

`dist/`, `node_modules/` and `tsconfig.tsbuildinfo` are generated. They are not part of the source deliverable; the complete dependency graph is in `package-lock.json`.

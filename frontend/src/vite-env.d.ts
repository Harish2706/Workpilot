/// <reference types="vite/client" />

interface ImportMetaEnv {
  readonly VITE_API_BASE_URL?: string;
  readonly VITE_EDGE_ADDONS_URL?: string;
  readonly VITE_CHROME_WEBSTORE_URL?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}

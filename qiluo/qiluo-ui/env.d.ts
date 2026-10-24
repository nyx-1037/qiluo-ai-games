/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** 接口请求前缀，如 /dev-api */
  readonly VITE_APP_BASE_API: string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}

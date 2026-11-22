interface ImportMetaEnv {
  /** Base URL of the Strapi CMS, for example http://127.0.0.1:1337 */
  readonly CMS_URL?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}

/** "1.1.0" in PROD, "1.1.0-qa.300" in QA, "1.1.0-dev.12" in the other runs (scripts/release-version.sh). */
const RELEASE_VERSION = /^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(-(qa|dev)\.\d+)?$/;

/**
 * Text of the footer (GPW-197). CI sets VITE_APP_VERSION when it builds the app. Without it, or with
 * something that is not a version, the app says that it is a development build and shows no number.
 */
export function versionLabel(version: string | undefined = import.meta.env.VITE_APP_VERSION): string {
  return version && RELEASE_VERSION.test(version) ? `Versión ${version}` : 'Versión de desarrollo';
}

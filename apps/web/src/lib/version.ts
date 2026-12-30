/** "1.1.0" in PROD, "1.1.0-qa.300" in QA, "1.1.0-dev.12" in the other runs (scripts/release-version.sh). */
const RELEASE_VERSION = /^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(-(qa|dev)\.\d+)?$/;

/**
 * Text of the footer (GPW-197). CI sets VITE_APP_VERSION when it builds the app. Without it, or with
 * something that is not a version, the app says that it is a development build and shows no number.
 */
export function versionLabel(version: string | undefined = import.meta.env.VITE_APP_VERSION): string {
  return version && RELEASE_VERSION.test(version) ? `Versión ${version}` : 'Versión de desarrollo';
}

/** Only a version that CI gave to a QA build. Anything else, a local build included, is not marked (GPW-218). */
export function isQa(version: string | undefined = import.meta.env.VITE_APP_VERSION): boolean {
  return !!version && RELEASE_VERSION.exec(version)?.[5] === 'qa';
}

const QA_MARK = '[QA] ';

/** The title of the tab, marked once in QA so that it is not taken for PROD. */
export function markedTitle(title: string, version: string | undefined = import.meta.env.VITE_APP_VERSION): string {
  return isQa(version) && !title.startsWith(QA_MARK) ? QA_MARK + title : title;
}

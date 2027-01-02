import { execFileSync } from 'node:child_process';
import { mkdirSync, writeFileSync } from 'node:fs';
import { _android, expect, type AndroidDevice, type Locator, type Page } from '@playwright/test';

const APP = 'com.liveauctions.mobile.qa';
const SHOTS = 'apps/mobile/test-results/screens';

const adb = (...args: string[]) => execFileSync('adb', args, { maxBuffer: 64 * 1024 * 1024 });
const shell = (command: string) => adb('shell', command).toString();

export const pause = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));
export const pressBack = () => shell('input keyevent KEYCODE_BACK');
export const airplane = (on: boolean) => shell(`cmd connectivity airplane-mode ${on ? 'enable' : 'disable'}`);
export const darkMode = (on: boolean) => shell(`cmd uimode night ${on ? 'yes' : 'no'}`);
export const isInFront = () => /(topResumedActivity|mResumedActivity).*/.exec(shell('dumpsys activity activities'))?.[0].includes(APP) ?? false;
export const keyboardIsOpen = () => shell('dumpsys input_method').includes('mInputShown=true');

/** What is on the screen, with the bars of the system. */
export async function photo(name: string): Promise<void> {
  await pause(1500); // the page is ready a moment before the phone draws it
  mkdirSync(SHOTS, { recursive: true });
  writeFileSync(`${SHOTS}/${name}.png`, adb('exec-out', 'screencap', '-p'));
}

/**
 * On a slow computer, the home screen of the emulator can stop answering. Android then shows "Pixel Launcher isn't
 * responding" over our app, and the touches of the test go to that message. This closes it and asks Android to show no
 * more: it ends the program that does not answer. If that program is our app, the test still fails, without its page.
 */
function closeSystemMessages(): void {
  shell('settings put global hide_error_dialogs 1');
  for (const [, name] of shell('dumpsys window windows').matchAll(/Application Not Responding: ([\w.]+)/g)) {
    shell(`am force-stop ${name}`);
  }
}

/** Android shows its messages again: the tests can also run on the phone of a person. */
export const restoreSystemMessages = () => shell('settings delete global hide_error_dialogs');

/** Installs the app without any data of a previous test. */
export function install(apk: string): void {
  adb('wait-for-device');
  try {
    adb('uninstall', APP);
  } catch {
    // It was not installed.
  }
  adb('install', apk);
  shell('settings put secure show_ime_with_hard_keyboard 1');
  closeSystemMessages();
}

let connected: AndroidDevice | undefined;

/** Opens the app from zero, like a person who closed it, and gives its page. */
export async function open(): Promise<Page> {
  await connected?.close();
  shell(`am force-stop ${APP}`);
  shell(`am start -W -n ${APP}/com.liveauctions.mobile.MainActivity`);
  [connected] = await _android.devices({ omitDriverInstall: true });
  // By process: the page of the app that was just closed can still be in the list.
  const socketName = `webview_devtools_remote_${shell(`pidof ${APP}`).trim()}`;
  const page = await (await connected.webView({ socketName })).page();
  await page.emulateMedia({ colorScheme: null }); // Playwright says light on its own: let the phone decide
  await expect(page.locator('#root > *').first()).toBeVisible();
  return page;
}

/** Height in pixels of the bars of the system, and where the page starts. */
async function frame(page: Page) {
  const [, width, height] = /(\d+)x(\d+)/.exec(shell('wm size'))!.map(Number);
  const bar = (type: string) => {
    const found = new RegExp(`type=${type}[^\\n]*?frame=\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]`).exec(shell('dumpsys window displays'));
    return found ? Number(found[4]) - Number(found[2]) : 0;
  };
  const view = await page.evaluate(() => ({ width: innerWidth, height: innerHeight }));
  const scale = width / view.width;
  // With an old WebView, Capacitor makes the page smaller. With a new one, the page goes under the bars.
  const behindBars = Math.abs(view.height * scale - height) < 4;
  return { scale, height, top: bar('statusBars'), bottom: bar('navigationBars'), start: behindBars ? 0 : bar('statusBars') };
}

/** Top and bottom of the element in pixels of the phone, and the space that the bars of the system leave. */
export async function place(page: Page, element: Locator) {
  const phone = await frame(page);
  // The text, not the background: a bar may have its colour under the clock.
  const box = await element.evaluate((node) => {
    const range = document.createRange();
    range.selectNodeContents(node);
    const { top, bottom } = range.getBoundingClientRect();
    return { top, bottom };
  });
  return {
    top: phone.start + box.top * phone.scale,
    bottom: phone.start + box.bottom * phone.scale,
    safeTop: phone.top,
    safeBottom: phone.height - phone.bottom,
  };
}

/** Touches the centre of the element as a finger does. */
export async function touch(page: Page, element: Locator): Promise<void> {
  const phone = await frame(page);
  const box = (await element.boundingBox())!;
  const x = Math.round((box.x + box.width / 2) * phone.scale);
  const y = Math.round(phone.start + (box.y + box.height / 2) * phone.scale);
  shell(`input tap ${x} ${y}`);
}

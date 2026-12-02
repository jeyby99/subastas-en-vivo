// Live Auctions desktop app: shows the build of apps/web in an Electron window.
// The web files are served from the custom app:// scheme so the React Router paths keep working.
const { app, BrowserWindow, net, protocol, shell } = require('electron');
const path = require('node:path');
const { pathToFileURL } = require('node:url');

// Packaged app: web files are copied to resources/web. Development: read apps/web/dist directly.
const WEB_ROOT = app.isPackaged
  ? path.join(process.resourcesPath, 'web')
  : path.join(__dirname, '..', 'web', 'dist');
const APP_ORIGIN = 'app://web';

protocol.registerSchemesAsPrivileged([
  { scheme: 'app', privileges: { standard: true, secure: true, supportFetchAPI: true } },
]);

function serveWebBuild() {
  protocol.handle('app', async (request) => {
    const { pathname } = new URL(request.url);
    const file = path.normalize(path.join(WEB_ROOT, decodeURIComponent(pathname)));
    // Never serve files outside the web build (path traversal).
    if (!file.startsWith(WEB_ROOT)) return new Response('Not found', { status: 404 });
    const response = await net.fetch(pathToFileURL(file).toString()).catch(() => null);
    if (response && response.ok) return response;
    // Unknown paths are app routes such as /subastas/42: answer with index.html.
    return net.fetch(pathToFileURL(path.join(WEB_ROOT, 'index.html')).toString());
  });
}

function createWindow() {
  const win = new BrowserWindow({
    width: 1280,
    height: 800,
    minWidth: 390,
    title: 'Subastas en vivo',
    backgroundColor: '#0B1530',
    webPreferences: { contextIsolation: true, nodeIntegration: false, sandbox: true },
  });

  // Links to other sites open in the system browser, never inside the app.
  win.webContents.setWindowOpenHandler(({ url }) => {
    if (url.startsWith('https://')) shell.openExternal(url);
    return { action: 'deny' };
  });
  win.webContents.on('will-navigate', (event, url) => {
    if (!url.startsWith(APP_ORIGIN)) event.preventDefault();
  });

  win.loadURL(`${APP_ORIGIN}/`);
}

app.whenReady().then(() => {
  serveWebBuild();
  createWindow();
  app.on('activate', () => {
    if (BrowserWindow.getAllWindows().length === 0) createWindow();
  });
});

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') app.quit();
});

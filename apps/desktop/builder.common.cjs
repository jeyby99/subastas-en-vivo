// electron-builder settings shared by the QA and PROD installers (GPW-221).
// Each environment has its own app id, name, icon and data folder, so both can be installed on one computer.
module.exports = ({ env, appId, name, productName, icon }) => ({
  appId,
  productName,
  // Electron names the data folder (session, local storage) after these two.
  extraMetadata: { name, productName },
  icon,
  files: ['main.cjs'],
  extraResources: [{ from: '../web/dist', to: 'web' }],
  directories: { output: 'release' },
  win: { target: [{ target: 'nsis', arch: ['x64'] }] },
  nsis: {
    artifactName: `LiveAuctions-${env}-\${version}-setup.\${ext}`,
    // Setup wizard for the current user, so it needs no administrator password.
    oneClick: false,
    perMachine: false,
    allowToChangeInstallationDirectory: true,
    createDesktopShortcut: true,
    createStartMenuShortcut: true,
    shortcutName: productName,
    installerLanguages: ['es_ES', 'en_US'],
    // Brand and team in the wizard. The images come from installer/*.svg (see installer/render-images.cjs).
    include: 'installer/installer.nsh',
    installerSidebar: 'installer/sidebar.bmp',
    installerHeader: 'installer/header.bmp',
  },
  mac: {
    target: [{ target: 'dmg', arch: ['arm64', 'x64'] }],
    category: 'public.app-category.shopping',
    // No Apple Developer certificate: ad-hoc signature, which Apple silicon needs to start the app.
    // The hardened runtime rejects Electron's own libraries without a real certificate.
    identity: '-',
    hardenedRuntime: false,
  },
  dmg: {
    artifactName: `LiveAuctions-${env}-\${version}-mac-\${arch}.\${ext}`,
    // The window has the size of the image. The icons go on both sides of its arrow.
    background: 'installer/dmg.png',
    iconSize: 96,
    contents: [
      { x: 300, y: 160, type: 'file' },
      { x: 524, y: 160, type: 'link', path: '/Applications' },
    ],
  },
});

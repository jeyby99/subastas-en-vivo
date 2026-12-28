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
  },
  mac: {
    target: [{ target: 'dmg', arch: ['arm64', 'x64'] }],
    category: 'public.app-category.shopping',
    // No Apple Developer certificate: ad-hoc signature, which Apple silicon needs to start the app.
    // The hardened runtime rejects Electron's own libraries without a real certificate.
    identity: '-',
    hardenedRuntime: false,
  },
  dmg: { artifactName: `LiveAuctions-${env}-\${version}-mac-\${arch}.\${ext}` },
});

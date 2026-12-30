# Logo (GPW-244)

A gold gavel with the waves of a live broadcast, on navy.

| File | Use |
|------|-----|
| `logo.svg` | Complete logo, from 48 px: app icons, sign-in page and installers |
| `logo-simple.svg` | Two waves and flat colors, for small sizes: browser tab and headers |

Colors: navy `#0B1530`, gold `#FFB020`, blue `#2F86FF`. In the complete logo, gold and blue are gradients.

## Change the logo

1. Edit the two drawings. Keep `<rect id="box">`: the script removes it where the system draws the background.
2. Run `node scripts/render-logo.cjs`. It writes the icons of the web, the landing page, Windows, macOS and Android, and adds the red QA mark to the QA icons.
3. Copy the shapes by hand to the one-color Android icon (`ic_launcher_monochrome.xml`) and to the drawings of `apps/desktop/installer`.
4. Change the version of the cache in `apps/web/public/sw.js`. Without this, a browser that already opened the app keeps the old icons.

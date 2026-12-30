import assert from 'node:assert/strict';
import { execFile } from 'node:child_process';
import { existsSync, mkdtempSync, readFileSync, rmSync } from 'node:fs';
import { createServer, type Server } from 'node:http';
import type { AddressInfo } from 'node:net';
import { join, relative } from 'node:path';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { promisify } from 'node:util';
import samplePages from '../src/content/info-pages.json' with { type: 'json' };
import { APP_URL } from '../src/lib/links.ts';

// Builds the whole site twice, first with a small server in place of Strapi and then with one that
// fails, and reads the HTML that a visitor would get (GPW-69).
const root = fileURLToPath(new URL('..', import.meta.url));
const folders: string[] = [];
let cms: Server;
let cmsUrl: string;
let cmsWorks = true;

const cmsPages = [
  { slug: 'second', title: 'Second page', summary: 'About the second.', position: 2, sections: [{ heading: 'Two', body: 'Text two' }] },
  {
    slug: 'first',
    title: 'First <page>',
    summary: 'About the "first".',
    position: 1,
    sections: [
      { heading: 'One <b>', body: '<script>alert(1)</script>' },
      { heading: 'More', body: 'Line 1\nLine 2' },
    ],
  },
];

/** Builds the site into a new folder of its own and returns a function that reads its pages. */
async function build() {
  const outDir = mkdtempSync(join(root, '.test-dist-'));
  folders.push(outDir);
  await promisify(execFile)(process.execPath, ['node_modules/astro/bin/astro.mjs', 'build', '--outDir', relative(root, outDir)], {
    cwd: root,
    // No API answers at this address: the auctions of the page are the samples.
    env: { ...process.env, CMS_URL: cmsUrl, AUCTIONS_API_URL: 'http://127.0.0.1:9', ASTRO_TELEMETRY_DISABLED: '1' },
  });
  return {
    has: (path: string) => existsSync(join(outDir, path)),
    read: (path: string) => readFileSync(join(outDir, path, 'index.html'), 'utf8'),
  };
}

type Site = Awaited<ReturnType<typeof build>>;
let site: Site;
let siteWithoutCms: Site;

const all = (html: string, pattern: RegExp) => [...html.matchAll(pattern)].map((match) => match[1]);

before(async () => {
  cms = createServer((request, response) => {
    const url = new URL(request.url ?? '/', 'http://cms');
    if (!cmsWorks || url.pathname !== '/api/info-pages') return response.writeHead(cmsWorks ? 404 : 503).end();
    // Strapi leaves the sections out unless the request asks for them.
    const data = cmsPages.map(({ sections, ...page }) =>
      url.searchParams.get('populate') === 'sections' ? { ...page, sections } : page,
    );
    return response.writeHead(200, { 'Content-Type': 'application/json' }).end(JSON.stringify({ data }));
  });
  await new Promise<void>((resolve) => cms.listen(0, '127.0.0.1', resolve));
  cmsUrl = `http://127.0.0.1:${(cms.address() as AddressInfo).port}`;

  site = await build();
  cmsWorks = false;
  siteWithoutCms = await build();
});

after(() => {
  cms.close();
  for (const folder of folders) rmSync(folder, { recursive: true, force: true });
});

test('lists the pages of the CMS by position', () => {
  const links = all(site.read('info'), /href="(\/info\/[^"]+)"/g);

  assert.deepEqual(links, ['/info/first/', '/info/second/']);
});

test('gives each page its own title, description and headings', () => {
  const html = site.read('info/first');

  assert.deepEqual(all(html, /<title>(.*?)<\/title>/g), ['First &lt;page&gt; | Live Auctions']);
  assert.deepEqual(all(html, /<meta name="description" content="(.*?)"/g), ['About the &quot;first&quot;.']);
  assert.deepEqual(all(html, /<h1[^>]*>(.*?)<\/h1>/g), ['First &lt;page&gt;']);
  assert.deepEqual(all(html, /<h2[^>]*>(.*?)<\/h2>/g), ['One &lt;b&gt;', 'More', 'Ready to see an auction?']);
});

test('shows the texts of the CMS as text, never as HTML', () => {
  const html = site.read('info/first');

  assert.ok(html.includes('&lt;script&gt;alert(1)&lt;/script&gt;'));
  assert.ok(!html.includes('<script>alert(1)'));
});

test('marks the current page in both menus', () => {
  const current = (path: string) => all(site.read(path), /<a href="([^"]+)" aria-current="(?:page|true)"/g);

  assert.deepEqual(current('info'), ['/info/']);
  assert.deepEqual(current('info/second'), ['/info/', '/info/second/']);
  assert.deepEqual(current(''), []);
});

test('reaches the auction app and the info pages from every page', () => {
  for (const path of ['', 'info', 'info/first', 'info/second']) {
    const html = site.read(path);
    assert.match(html, new RegExp(`<a href="${APP_URL}" class="gold"`), `/${path} has no button to the app`);
    assert.match(html, /<a href="\/info\/"/, `/${path} has no link to the info pages`);
  }
});

test('has no broken internal links', () => {
  for (const path of ['', 'info', 'info/first', 'info/second']) {
    for (const link of all(site.read(path), /<a [^>]*href="(\/[^"]*)"/g)) {
      const [target, id] = link.split('#');
      assert.ok(site.has(join(target, 'index.html')), `/${path} links to ${link}`);
      if (id) assert.ok(site.read(target).includes(`id="${id}"`), `/${path} links to ${link}`);
    }
  }
});

test('builds the sample pages when the CMS does not answer', () => {
  for (const { slug, title } of samplePages) {
    assert.ok(siteWithoutCms.read(`info/${slug}`).includes(`${title}</h1>`));
  }
  assert.ok(!siteWithoutCms.has('info/first'));
});

// The numbers of docs/design/ui-libraries.md (GPW-160): each version built on its own, and its lines.
//   npm run measure -w live-auctions-ui-lab
import { readFileSync } from 'node:fs';
import { gzipSync } from 'node:zlib';
import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import { build } from 'vite';

process.chdir(import.meta.dirname);

/** A page that renders `element` and nothing else. The tokens are in every one, so they cancel out. */
const page = (imports, element) => `
  import '../web/src/styles/tokens.css';
  import { createElement as h } from 'react';
  import { createRoot } from 'react-dom/client';
  ${imports}
  createRoot(document.body).render(${element});
`;

const pages = {
  'React alone': page('', "h('form')"),
  'React Hook Form, no styles (what the web app uses)': page(
    "import { useForm } from 'react-hook-form';",
    "h(() => { const { register, handleSubmit } = useForm(); return h('form', { onSubmit: handleSubmit(alert) }, h('input', register('email'))); })",
  ),
  'Formik + Yup, no styles': page(
    "import { useSignUp } from '/src/useSignUp';",
    "h(() => { const { formik, submit } = useSignUp(); return h('form', { onSubmit: submit }, h('input', formik.getFieldProps('email'))); })",
  ),
  'Formik + Yup with Tailwind': page("import '/src/ui-lab.css'; import { FormikTailwind } from '/src/FormikTailwind';", 'h(FormikTailwind)'),
  'Chakra UI': page("import { ChakraForm } from '/src/ChakraForm';", 'h(ChakraForm)'),
  MUI: page("import { MuiForm } from '/src/MuiForm';", 'h(MuiForm)'),
};

async function sizes(code) {
  const result = await build({
    configFile: false,
    logLevel: 'silent',
    plugins: [
      react(),
      tailwindcss(),
      { name: 'one-page', resolveId: (id) => (id === 'virtual:page' ? '\0page.js' : null), load: (id) => (id === '\0page.js' ? code : null) },
    ],
    build: { write: false, assetsInlineLimit: 0, rolldownOptions: { input: 'virtual:page' } },
  });
  const files = [result].flat().flatMap((bundle) => bundle.output);
  const gzip = (extension) =>
    files.filter((file) => file.fileName.endsWith(extension)).reduce((sum, file) => sum + gzipSync(file.code ?? file.source).length, 0);
  return { js: gzip('.js'), css: gzip('.css') };
}

const kB = (bytes) => (bytes / 1000).toFixed(1);

console.log('| Page | JS (kB, gzip) | CSS (kB, gzip) | Added to React (kB, gzip) |\n|---|---|---|---|');
let base;
for (const [name, code] of Object.entries(pages)) {
  const { js, css } = await sizes(code);
  base ??= js + css;
  console.log(`| ${name} | ${kB(js)} | ${kB(css)} | ${kB(js + css - base)} |`);
}

/** Lines that are not empty and not only a comment. */
const lines = (text) => text.split('\n').filter((line) => line.trim() && !/^\s*(\/\/|\/\*|\*|\{\/\*)/.test(line)).length;
const source = (file) => readFileSync(file, 'utf8');
const webForm = source('../web/src/pages/Auth.tsx');

console.log('\n| Code | Lines |\n|---|---|');
for (const [name, text] of [
  ['Rules and form state, shared by the three (`rules.ts`, `useSignUp.ts`)', source('src/rules.ts') + source('src/useSignUp.ts')],
  ['Tailwind version (`FormikTailwind.tsx`)', source('src/FormikTailwind.tsx')],
  ['Chakra UI version and its theme (`ChakraForm.tsx`)', source('src/ChakraForm.tsx')],
  ['MUI version and its theme (`MuiForm.tsx`)', source('src/MuiForm.tsx')],
  ['The sign-up form of the web app (`SignUp` in `Auth.tsx`, with its rules)', webForm.slice(webForm.indexOf('interface SignUpForm'))],
]) {
  console.log(`| ${name} | ${lines(text)} |`);
}

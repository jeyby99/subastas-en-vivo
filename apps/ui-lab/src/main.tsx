import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { versions } from './versions';
import '@fontsource-variable/plus-jakarta-sans/wght.css';
import '../../web/src/styles/tokens.css';
import './ui-lab.css';

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <main>
      <h1>One sign-up form, several libraries (GPW-160)</h1>
      <div className="versions">
        {versions.map(([name, Form]) => (
          <section key={name} className="version" aria-label={name}>
            <h2>{name}</h2>
            <Form />
          </section>
        ))}
      </div>
    </main>
  </StrictMode>,
);

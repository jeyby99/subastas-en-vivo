import { createRoot } from 'react-dom/client';
import { App } from './App';
import './layout.css';

// Add ?wf to the URL (for example http://127.0.0.1:5180/?wf#/auctions) to see the gray wireframe (GPW-35).
// Without it, the prototype uses the visual design (GPW-36 onwards).
const wireframe = new URLSearchParams(window.location.search).has('wf');
const look = wireframe ? import('./wireframe.css') : import('./theme.css');

look.then(() => {
  createRoot(document.getElementById('root')!).render(<App />);
});

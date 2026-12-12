import { createRoot } from 'react-dom/client';
import { App } from './App';
import './styles.css';

// No <StrictMode> here on purpose: in development it renders every component twice,
// which would double the render counters this demo uses to make a point.
createRoot(document.getElementById('root')!).render(<App />);

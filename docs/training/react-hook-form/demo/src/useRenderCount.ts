import { useRef } from 'react';

// Counts how many times a component renders. Used only to show that
// React Hook Form does not re-render the form on every keystroke.
export function useRenderCount(): number {
  const count = useRef(0);
  count.current += 1;
  return count.current;
}

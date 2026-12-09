import { useTheme } from '../lib/theme';
import { Icon } from './Icon';

/** Header button that switches between the light and the dark theme (GPW-143). */
export function ThemeToggle() {
  const { shown, toggle } = useTheme();
  const dark = shown === 'dark';
  return (
    <button
      className="theme-toggle"
      type="button"
      aria-label={dark ? 'Activar modo claro' : 'Activar modo oscuro'}
      onClick={toggle}
    >
      <Icon name={dark ? 'sun' : 'moon'} size={20} />
    </button>
  );
}

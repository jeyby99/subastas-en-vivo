import Button from '@mui/material/Button';
import Checkbox from '@mui/material/Checkbox';
import FormControl from '@mui/material/FormControl';
import FormControlLabel from '@mui/material/FormControlLabel';
import FormHelperText from '@mui/material/FormHelperText';
import Stack from '@mui/material/Stack';
import { createTheme, ThemeProvider } from '@mui/material/styles';
import TextField from '@mui/material/TextField';
import { useId } from 'react';
import { Sent } from './Sent';
import { labels, textFields, useSignUp } from './useSignUp';

const color = (name: string) => `var(${name})`;
/** MUI computes lighter and darker shades from `main`; with CSS variables we give it all of them. */
const shades = (name: string) => ({ main: color(name), light: color(name), dark: color(name), contrastText: color('--color-text-inverse') });

const theme = createTheme({
  cssVariables: { nativeColor: true },
  palette: {
    primary: { ...shades('--color-action-primary'), dark: color('--color-action-primary-hover') },
    error: shades('--color-status-danger-text'),
    text: { primary: color('--color-text-primary'), secondary: color('--color-text-secondary') },
    background: { default: color('--color-bg-page'), paper: color('--color-bg-surface') },
  },
  typography: { fontFamily: color('--font'), button: { textTransform: 'none' } },
  components: {
    // The outline of MUI is black with opacity, which disappears on the dark theme.
    MuiOutlinedInput: { styleOverrides: { notchedOutline: { borderColor: color('--color-border-strong') } } },
  },
});

export function MuiForm() {
  const { formik, sent, error, submit } = useSignUp();
  const termsError = useId();

  return (
    <ThemeProvider theme={theme}>
      <Stack component="form" spacing={2} onSubmit={submit} noValidate>
        {textFields.map(({ name, type, autoComplete }) => (
          <TextField
            key={name}
            label={labels[name]}
            type={type}
            autoComplete={autoComplete}
            error={!!error(name)}
            helperText={error(name)}
            {...formik.getFieldProps(name)}
          />
        ))}
        <FormControl error={!!error('terms')}>
          <FormControlLabel
            label={labels.terms}
            control={
              <Checkbox
                {...formik.getFieldProps({ name: 'terms', type: 'checkbox' })}
                slotProps={{ input: { 'aria-invalid': !!error('terms'), 'aria-describedby': error('terms') ? termsError : undefined } }}
              />
            }
          />
          {error('terms') && <FormHelperText id={termsError}>{error('terms')}</FormHelperText>}
        </FormControl>
        <Button type="submit" variant="contained">
          Crear cuenta
        </Button>
        <Sent data={sent} />
      </Stack>
    </ThemeProvider>
  );
}

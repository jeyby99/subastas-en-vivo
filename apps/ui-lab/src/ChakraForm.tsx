import { Button, ChakraProvider, Checkbox, createSystem, defaultConfig, defineConfig, Field, Input, Stack } from '@chakra-ui/react';
import { Sent } from './Sent';
import { labels, textFields, useSignUp } from './useSignUp';

const token = (name: string) => ({ value: `var(${name})` });

// Chakra styles the whole page (html and every element) by default. Without that and with its reset only inside this
// form, the other versions on the page stay as they are.
const { globalCss: _, ...config } = defaultConfig;

const system = createSystem(
  config,
  defineConfig({
    preflight: { scope: '.chakra-form' },
    theme: {
      tokens: { fonts: { body: token('--font'), heading: token('--font') } },
      semanticTokens: {
        colors: {
          bg: { DEFAULT: token('--color-bg-surface'), panel: token('--color-bg-surface') },
          fg: { DEFAULT: token('--color-text-primary'), error: token('--color-status-danger-text') },
          border: { DEFAULT: token('--color-border-strong'), error: token('--color-status-danger-text') },
          action: {
            solid: token('--color-action-primary'),
            contrast: token('--color-text-inverse'),
            focusRing: token('--color-focus'),
          },
        },
      },
    },
  }),
);

export function ChakraForm() {
  const { formik, sent, error, submit } = useSignUp();

  return (
    <ChakraProvider value={system}>
      <Stack asChild className="chakra-form" gap="4">
        <form onSubmit={submit} noValidate>
          {textFields.map(({ name, type, autoComplete }) => (
            <Field.Root key={name} invalid={!!error(name)}>
              <Field.Label>{labels[name]}</Field.Label>
              <Input type={type} autoComplete={autoComplete} {...formik.getFieldProps(name)} />
              <Field.ErrorText>{error(name)}</Field.ErrorText>
            </Field.Root>
          ))}
          <Field.Root invalid={!!error('terms')}>
            <Checkbox.Root
              colorPalette="action"
              checked={formik.values.terms}
              onCheckedChange={({ checked }) => formik.setFieldValue('terms', checked === true)}
            >
              <Checkbox.HiddenInput name="terms" />
              <Checkbox.Control />
              <Checkbox.Label>{labels.terms}</Checkbox.Label>
            </Checkbox.Root>
            <Field.ErrorText>{error('terms')}</Field.ErrorText>
          </Field.Root>
          <Button type="submit" colorPalette="action">
            Crear cuenta
          </Button>
          <Sent data={sent} />
        </form>
      </Stack>
    </ChakraProvider>
  );
}

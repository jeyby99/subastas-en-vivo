import type { ComponentType } from 'react';
import { ChakraForm } from './ChakraForm';
import { FormikTailwind } from './FormikTailwind';
import { MuiForm } from './MuiForm';

/** One entry for each version of the form: the page and the tests go through this list. */
export const versions: [string, ComponentType][] = [
  ['Formik + Yup with Tailwind', FormikTailwind],
  ['Chakra UI', ChakraForm],
  ['MUI', MuiForm],
];

import { useFormik } from 'formik';
import { useState, type FormEvent } from 'react';
import { initialValues, signUpSchema, type SignUpValues } from './rules';

export const labels = {
  displayName: 'Nombre completo',
  email: 'Correo electrónico',
  city: 'Ciudad',
  password: 'Contraseña',
  confirm: 'Repite la contraseña',
  terms: 'Acepto los términos y la penalización del 10 % si me retiro después de ganar.',
};

export const textFields = [
  { name: 'displayName', type: 'text', autoComplete: 'name' },
  { name: 'email', type: 'email', autoComplete: 'email' },
  { name: 'city', type: 'text', autoComplete: 'address-level2' },
  { name: 'password', type: 'password', autoComplete: 'new-password' },
  { name: 'confirm', type: 'password', autoComplete: 'new-password' },
] as const;

/** Formik + Yup, the same in every version: only the look of the form changes. */
export function useSignUp() {
  const [sent, setSent] = useState('');
  const formik = useFormik({
    initialValues,
    validationSchema: signUpSchema,
    // Nothing is sent: this app only shows what it would send.
    onSubmit: ({ displayName, email, city }) =>
      setSent(JSON.stringify({ displayName, email, city, password: '••••••••' }, null, 2)),
  });

  return {
    formik,
    sent,
    error: (name: keyof SignUpValues) => (formik.touched[name] ? formik.errors[name] : undefined),
    submit: (event: FormEvent<Element>) => {
      setSent('');
      formik.handleSubmit(event as FormEvent<HTMLFormElement>);
    },
  };
}

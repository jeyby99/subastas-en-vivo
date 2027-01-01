import * as yup from 'yup';

/** The messages of the sign-up form of apps/web (pages/Auth.tsx). A test keeps them equal. */
export const messages = {
  nameRequired: 'Ingresa tu nombre.',
  nameLength: 'El nombre debe tener entre 2 y 60 caracteres.',
  emailRequired: 'Ingresa tu correo.',
  emailFormat: 'Revisa el formato del correo.',
  cityLength: 'La ciudad debe tener entre 2 y 60 caracteres.',
  passwordShort: 'Mínimo 8 caracteres.',
  passwordLong: 'La contraseña es demasiado larga.',
  confirm: 'Las contraseñas no coinciden.',
  terms: 'Debes aceptar los términos.',
};

export const initialValues = { displayName: '', email: '', city: 'Quito', password: '', confirm: '', terms: false };
export type SignUpValues = typeof initialValues;

const between2And60 = (value: string) => value.trim().length >= 2 && value.trim().length <= 60;
/** BCrypt reads at most 72 bytes of a password. */
const bytes = (value: string) => new TextEncoder().encode(value).length;

/** One message per field: the one of the first rule that fails. Formik turns '' into undefined. */
const text = (check: (value: string, values: Partial<SignUpValues>) => string | undefined) =>
  yup.string().test('rule', '', function (value) {
    const message = check(value ?? '', this.parent);
    return message ? this.createError({ message }) : true;
  });

export const signUpSchema = yup.object({
  displayName: text((value) => (!value ? messages.nameRequired : between2And60(value) ? undefined : messages.nameLength)),
  email: text((value) => {
    if (!value) return messages.emailRequired;
    return value.length > 254 || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value) ? messages.emailFormat : undefined;
  }),
  city: text((value) => (between2And60(value) ? undefined : messages.cityLength)),
  password: text((value) => {
    if (value.length < 8) return messages.passwordShort;
    return bytes(value) > 72 ? messages.passwordLong : undefined;
  }),
  confirm: text((value, values) => (value === (values.password ?? '') ? undefined : messages.confirm)),
  terms: yup.boolean().oneOf([true], messages.terms),
});

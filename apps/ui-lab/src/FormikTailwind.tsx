import { useId } from 'react';
import { Sent } from './Sent';
import { labels, textFields, useSignUp } from './useSignUp';

// Tailwind with our tokens. Without preflight, each control asks for its own border and box.
const control = 'box-border w-full rounded-md border border-solid border-(--color-border-strong) bg-surface p-3 text-ink aria-invalid:border-danger';

export function FormikTailwind() {
  const { formik, sent, error, submit } = useSignUp();
  const id = useId();
  /** Ties a control to its message, so a screen reader says it with the field. */
  const errorProps = (name: keyof typeof labels) => ({
    'aria-invalid': !!error(name),
    'aria-describedby': error(name) ? `${id}-${name}-error` : undefined,
  });
  const message = (name: keyof typeof labels) =>
    error(name) && (
      <span id={`${id}-${name}-error`} className="text-danger">
        {error(name)}
      </span>
    );

  return (
    <form className="flex flex-col gap-4" onSubmit={submit} noValidate>
      {textFields.map(({ name, type, autoComplete }) => (
        <div key={name} className="flex flex-col gap-1">
          <label htmlFor={`${id}-${name}`}>{labels[name]}</label>
          <input id={`${id}-${name}`} className={control} type={type} autoComplete={autoComplete} {...errorProps(name)} {...formik.getFieldProps(name)} />
          {message(name)}
        </div>
      ))}
      <label className="flex gap-2">
        <input type="checkbox" {...errorProps('terms')} {...formik.getFieldProps({ name: 'terms', type: 'checkbox' })} />
        {labels.terms}
      </label>
      {message('terms')}
      <button className="cursor-pointer rounded-md border-0 bg-action p-3 font-bold text-(--color-text-inverse) hover:bg-action-hover" type="submit">
        Crear cuenta
      </button>
      <Sent data={sent} />
    </form>
  );
}

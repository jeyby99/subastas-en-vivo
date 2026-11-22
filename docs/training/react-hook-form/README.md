# React Hook Form

Study notes for Jira task **GPW-12** (Sprint 1, epic E1 Technology training). Owner: Jhon. Reviewer: Steven.

## What it is

[React Hook Form](https://react-hook-form.com/) (RHF) is a small library for building forms in React. It gives one hook, `useForm`, that registers the inputs, validates them and hands you clean values on submit.

## What problem it solves

A form written with plain React usually keeps every field in state (`useState`) and updates it on every keystroke. That means:

- a re-render of the whole form for each character typed;
- a lot of repeated code for values, errors, "touched" flags and submit state;
- validation logic spread across `onChange` handlers.

RHF removes most of that code and avoids those re-renders.

## How it works

1. **Uncontrolled inputs.** Instead of storing each value in React state, RHF keeps a reference to the real DOM input (`ref`) and reads the value when it needs it. React only re-renders when something visible changes, such as an error message.
2. **`register`** connects an input to the form. It returns `name`, `ref`, `onChange` and `onBlur`, which you spread on the input with `{...register('amount', rules)}`.
3. **Validation rules** use the same names as HTML validation: `required`, `min`, `max`, `minLength`, `maxLength`, `pattern`, plus `validate` for custom functions. Each rule can carry its own error message.
4. **`handleSubmit(onSubmit)`** validates every field first. It calls `onSubmit(values)` only if all rules pass; otherwise it fills `formState.errors` and focuses the first invalid field.
5. **`formState`** exposes `errors`, `isSubmitting`, `isSubmitSuccessful`, `isDirty` and more. RHF uses a proxy, so a component only re-renders for the parts of `formState` it actually reads.
6. **`mode`** decides when validation runs: `onSubmit` (default), `onBlur`, `onChange`, `onTouched` or `all`.

## Syntax

```tsx
import { useForm } from 'react-hook-form';

interface BidFormValues {
  amount: number;
}

const { register, handleSubmit, formState: { errors, isSubmitting } } =
  useForm<BidFormValues>({ defaultValues: { amount: 105 } });

const onSubmit = async ({ amount }: BidFormValues) => {
  await placeBid(amount); // only runs when the form is valid
};

<form onSubmit={handleSubmit(onSubmit)} noValidate>
  <input
    type="number"
    {...register('amount', {
      valueAsNumber: true,
      required: 'Enter an amount.',
      min: { value: 105, message: 'The minimum bid is $105.' },
    })}
  />
  {errors.amount && <p>{errors.amount.message}</p>}
  <button disabled={isSubmitting}>Bid</button>
</form>
```

`valueAsNumber` matters for prices: an HTML input always returns text, and this option turns it into a number before validation.

## Where it fits in Live Auctions

| Form | Rules RHF would handle |
|---|---|
| **Place a bid** (auction room) | Required, whole dollars, at least current price + $5. `isSubmitting` disables the button while the bid travels to the API, so a double tap does not send two bids. |
| **Log in** | Valid email, password of at least 8 characters, validation on blur. |
| **Sign up** | Same as login, plus "passwords match" with `validate`. |
| **Publish an item** (seller) | Title, description, starting price above zero, closing time in the future. |

The **card form is not built with RHF**: card numbers go into the payment provider's secure fields (see the payments slide of the proposal), so they never pass through our code.

Client-side validation only improves the experience. The Spring Boot API must still check every rule, because anyone can call the API without our frontend.

## Demo

[`demo/`](demo/) is a small Vite + React + TypeScript app with the two most important forms: **Place a bid** and **Log in**.

```powershell
cd docs/training/react-hook-form/demo
npm.cmd ci
npm.cmd run dev
```

Open http://127.0.0.1:5173 and try:

1. Bid `102` while the price is $100: the form shows "The minimum bid is $105" and does not submit.
2. Bid `110`: the button shows "Sending…", the current price becomes $110 and the field suggests $115.
3. Type in any field and watch "Renders of this form": it does not grow with each keystroke. It only changes when the form state that the component reads changes (an error appears, or a submit starts or ends).

Other commands: `npm.cmd run typecheck` and `npm.cmd run build`.

## Pros and cons

| Pros | Cons |
|---|---|
| Fewer re-renders and less code than state-per-field | Controlled UI libraries need the `Controller` wrapper |
| Built-in rules use familiar HTML names | Complex rules are cleaner with a schema library such as Zod, which adds a dependency |
| Works with TypeScript: field names and values are typed | Another library to learn for the team |
| Small bundle, no extra dependencies | |

For bigger forms, RHF can take a Zod or Yup schema through `@hookform/resolvers`, so the same schema can describe the data shape and its rules.

## Sources

- React Hook Form, Get started: https://react-hook-form.com/get-started
- `useForm` API: https://react-hook-form.com/docs/useform
- `register` API: https://react-hook-form.com/docs/useform/register
- `handleSubmit` API: https://react-hook-form.com/docs/useform/handlesubmit
- `formState` API: https://react-hook-form.com/docs/useform/formstate
- Schema resolvers: https://github.com/react-hook-form/resolvers
- React docs, controlled inputs: https://react.dev/reference/react-dom/components/input#controlling-an-input-with-a-state-variable

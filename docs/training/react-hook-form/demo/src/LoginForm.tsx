import { useForm } from 'react-hook-form';
import { useRenderCount } from './useRenderCount';

interface LoginFormValues {
  email: string;
  password: string;
}

export function LoginForm() {
  const renders = useRenderCount();
  const {
    register,
    handleSubmit,
    formState: { errors, isSubmitSuccessful },
  } = useForm<LoginFormValues>({
    defaultValues: { email: '', password: '' },
    mode: 'onBlur', // validate each field when the user leaves it
  });

  // In the real app this would call POST /api/auth/login and store the JWT.
  const onSubmit = (values: LoginFormValues) => {
    console.info('Login form is valid', { email: values.email });
  };

  return (
    <form className="card" onSubmit={handleSubmit(onSubmit)} noValidate>
      <h2>Log in</h2>

      <label htmlFor="email">Email</label>
      <input
        id="email"
        type="email"
        autoComplete="email"
        aria-invalid={errors.email ? 'true' : 'false'}
        {...register('email', {
          required: 'Enter your email.',
          pattern: { value: /^[^\s@]+@[^\s@]+\.[^\s@]+$/, message: 'Enter a valid email address.' },
        })}
      />
      {errors.email && <p className="error">{errors.email.message}</p>}

      <label htmlFor="password">Password</label>
      <input
        id="password"
        type="password"
        autoComplete="current-password"
        aria-invalid={errors.password ? 'true' : 'false'}
        {...register('password', {
          required: 'Enter your password.',
          minLength: { value: 8, message: 'The password has at least 8 characters.' },
        })}
      />
      {errors.password && <p className="error">{errors.password.message}</p>}

      <button type="submit">Log in</button>
      {isSubmitSuccessful && <p className="ok">Valid form. The app would now call the login API.</p>}
      <p className="muted small">Renders of this form: {renders}</p>
    </form>
  );
}

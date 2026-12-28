import { useMutation, type UseMutationOptions, type UseMutationResult } from '@tanstack/react-query';
import { useRef } from 'react';

type SubmitOptions<Data, Input> = Pick<UseMutationOptions<Data, Error, Input>, 'mutationFn' | 'onMutate' | 'onSuccess' | 'onError'>;

/**
 * The mutation of a form (GPW-231). A second click before the answer sends nothing: `isPending` only
 * changes on the next render, too late for a double click.
 */
export function useSubmitOnce<Data, Input>(
  options: SubmitOptions<Data, Input>,
): Pick<UseMutationResult<Data, Error, Input>, 'isPending'> & { submit(input: Input): void } {
  const sending = useRef(false);
  const { mutate, isPending } = useMutation<Data, Error, Input>({
    ...options,
    // Without a connection it fails at once. By default it would wait and be sent later, by surprise.
    networkMode: 'always',
    // The input can be a password: it does not stay in the memory of the client.
    gcTime: 0,
    onSettled: () => {
      sending.current = false;
    },
  });
  return {
    isPending,
    submit(input) {
      if (sending.current) return;
      sending.current = true;
      mutate(input);
    },
  };
}

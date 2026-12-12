import { useState } from 'react';
import { useForm } from 'react-hook-form';
import { useRenderCount } from './useRenderCount';

// Business rule from the project: every bid must be at least $5 above the current price.
const MIN_INCREMENT = 5;

interface BidFormValues {
  amount: number;
}

// Simulates the API call that would send the bid to the Spring Boot backend.
function placeBid(amount: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, 800, amount));
}

export function BidForm() {
  const [currentPrice, setCurrentPrice] = useState(100);
  const minimumBid = currentPrice + MIN_INCREMENT;
  const renders = useRenderCount();

  const {
    register,
    handleSubmit,
    reset,
    formState: { errors, isSubmitting },
  } = useForm<BidFormValues>({
    defaultValues: { amount: minimumBid },
    mode: 'onSubmit', // validate when the user submits, then again on every change
  });

  // handleSubmit only calls this function when every rule passes.
  const onSubmit = async ({ amount }: BidFormValues) => {
    await placeBid(amount);
    setCurrentPrice(amount);
    reset({ amount: amount + MIN_INCREMENT }); // suggest the next valid bid
  };

  return (
    <form className="card" onSubmit={handleSubmit(onSubmit)} noValidate>
      <h2>Place a bid</h2>
      <p>
        Current price: <strong>${currentPrice}</strong> · minimum bid: <strong>${minimumBid}</strong>
      </p>

      <label htmlFor="amount">Your bid (USD)</label>
      <input
        id="amount"
        type="number"
        inputMode="decimal"
        aria-invalid={errors.amount ? 'true' : 'false'}
        {...register('amount', {
          valueAsNumber: true, // the input gives a string; this turns it into a number
          required: 'Enter an amount.',
          min: { value: minimumBid, message: `The minimum bid is $${minimumBid}.` },
          validate: (value) => Number.isInteger(value) || 'Use whole dollars.',
        })}
      />
      {errors.amount && <p className="error">{errors.amount.message}</p>}

      <button type="submit" disabled={isSubmitting}>
        {isSubmitting ? 'Sending…' : 'Bid'}
      </button>
      <p className="muted small">Renders of this form: {renders}</p>
    </form>
  );
}

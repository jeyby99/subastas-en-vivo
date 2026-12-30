/**
 * The only file that knows Stripe.js (GPW-66). The card is typed in a frame of Stripe: this code never
 * sees the number, the expiry date or the security code.
 */
import { loadStripe } from '@stripe/stripe-js/pure';
import type { Appearance } from '@stripe/stripe-js';
import type { CardRegistration } from '../api';

export type CardResult = { accepted: true } | { accepted: false; message: string };

export interface CardFields {
  mount(box: HTMLElement, events: { onReady(): void; onFailed(): void }): void;
  setTheme(theme: 'light' | 'dark'): void;
  /** Sends the card to Stripe. After a declined one, the same fields accept another try. */
  confirm(): Promise<CardResult>;
  destroy(): void;
}

const NOT_SAVED = 'No pudimos guardar la tarjeta. Inténtalo otra vez.';
const NOT_CONFIRMED = 'Tu banco no confirmó la tarjeta. Inténtalo otra vez o usa otra.';

/** The frame cannot read our CSS, so it gets the values of the tokens. */
function appearance(theme: 'light' | 'dark'): Appearance {
  const styles = getComputedStyle(document.documentElement);
  const tokens = {
    colorPrimary: '--color-text-link',
    colorBackground: '--color-bg-input',
    colorText: '--color-text-primary',
    colorTextSecondary: '--color-text-secondary',
    colorDanger: '--color-status-danger-text',
  };
  const colors = Object.entries(tokens)
    .map(([name, token]) => [name, styles.getPropertyValue(token).trim()])
    .filter(([, value]) => value);
  return {
    theme: theme === 'dark' ? 'night' : 'stripe',
    variables: { ...Object.fromEntries(colors), fontFamily: 'system-ui, sans-serif', borderRadius: '12px' },
  };
}

/** Downloads Stripe.js the first time. It fails without a connection or when the page may not load it. */
export async function openCardFields(
  { clientSecret, publishableKey }: CardRegistration,
  theme: 'light' | 'dark',
): Promise<CardFields> {
  const stripe = await loadStripe(publishableKey);
  if (!stripe) throw new Error('Stripe.js did not load.');
  const elements = stripe.elements({ clientSecret, locale: 'es', appearance: appearance(theme) });
  const fields = elements.create('payment', {
    // Our own sentence next to the button asks for the consent.
    terms: { card: 'never' },
    wallets: { applePay: 'never', googlePay: 'never', link: 'never' },
  });

  return {
    mount(box, { onReady, onFailed }) {
      fields.on('ready', onReady);
      fields.on('loaderror', onFailed);
      fields.mount(box);
    },
    setTheme: (next) => elements.update({ appearance: appearance(next) }),
    async confirm() {
      const { error, setupIntent } = await stripe.confirmSetup({ elements, redirect: 'if_required' });
      const status = setupIntent?.status ?? error?.setup_intent?.status;
      // An answer that was lost: Stripe had already accepted this card.
      if (status === 'succeeded' || status === 'processing') return { accepted: true };
      // A failed 3D Secure can come as an invalid_request_error, whose message is for developers.
      if (error?.code === 'setup_intent_authentication_failure') return { accepted: false, message: NOT_CONFIRMED };
      // Only these messages are written for the buyer.
      const forBuyer = error?.type === 'card_error' || error?.type === 'validation_error';
      return { accepted: false, message: (forBuyer && error.message) || NOT_SAVED };
    },
    destroy: () => fields.destroy(),
  };
}

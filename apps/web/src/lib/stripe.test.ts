import { beforeEach, describe, expect, it, vi } from 'vitest';
import { openCardFields } from './stripe';

const mocks = vi.hoisted(() => ({ loadStripe: vi.fn() }));
vi.mock('@stripe/stripe-js/pure', () => ({ loadStripe: mocks.loadStripe }));

const registration = { clientSecret: 'seti_1_secret_1', publishableKey: 'pk_test_1' };

describe('openCardFields (GPW-66)', () => {
  const fields = { on: vi.fn(), mount: vi.fn(), destroy: vi.fn() };
  const elements = { create: vi.fn(() => fields), update: vi.fn() };
  const stripe = { elements: vi.fn((_options: unknown) => elements), confirmSetup: vi.fn() };

  beforeEach(() => {
    vi.clearAllMocks();
    mocks.loadStripe.mockResolvedValue(stripe);
  });

  it('uses the key and the secret of the registration, and the colours of the theme', async () => {
    document.documentElement.style.setProperty('--color-text-primary', '#101828');
    const card = await openCardFields(registration, 'dark');
    expect(mocks.loadStripe).toHaveBeenCalledWith('pk_test_1');
    expect(stripe.elements.mock.calls[0][0]).toMatchObject({
      clientSecret: 'seti_1_secret_1',
      locale: 'es',
      appearance: { theme: 'night', variables: { colorText: '#101828' } },
    });

    card.setTheme('light');
    expect(elements.update).toHaveBeenCalledWith({ appearance: expect.objectContaining({ theme: 'stripe' }) });
    document.documentElement.style.removeProperty('--color-text-primary');
  });

  it('mounts the fields and closes them', async () => {
    const box = document.createElement('div');
    const events = { onReady: vi.fn(), onFailed: vi.fn() };
    const card = await openCardFields(registration, 'light');
    card.mount(box, events);
    expect(fields.mount).toHaveBeenCalledWith(box);
    expect(fields.on.mock.calls).toEqual([['ready', events.onReady], ['loaderror', events.onFailed]]);
    card.destroy();
    expect(fields.destroy).toHaveBeenCalled();
  });

  it.each([
    ['accepted', { setupIntent: { status: 'succeeded' } }, { accepted: true }],
    ['still in process', { setupIntent: { status: 'processing' } }, { accepted: true }],
    ['accepted before, in an answer that was lost', { error: { type: 'invalid_request_error', setup_intent: { status: 'succeeded' } } }, { accepted: true }],
    ['declined', { error: { type: 'card_error', message: 'Tu tarjeta fue rechazada.' } }, { accepted: false, message: 'Tu tarjeta fue rechazada.' }],
    ['refused for a reason of ours', { error: { type: 'invalid_request_error', message: 'No such setupintent' } }, { accepted: false, message: 'No pudimos guardar la tarjeta. Inténtalo otra vez.' }],
    ['not confirmed by the bank', { error: { type: 'invalid_request_error', code: 'setup_intent_authentication_failure', message: 'The provided PaymentMethod has failed authentication.', setup_intent: { status: 'requires_payment_method' } } }, { accepted: false, message: 'Tu banco no confirmó la tarjeta. Inténtalo otra vez o usa otra.' }],
    ['left without an answer of the bank', { setupIntent: { status: 'requires_action' } }, { accepted: false, message: 'No pudimos guardar la tarjeta. Inténtalo otra vez.' }],
  ])('tells a card that was %s', async (_, answer, expected) => {
    stripe.confirmSetup.mockResolvedValue(answer);
    const card = await openCardFields(registration, 'light');
    await expect(card.confirm()).resolves.toEqual(expected);
    expect(stripe.confirmSetup).toHaveBeenCalledWith({ elements, redirect: 'if_required' });
  });

  it('fails when there is no Stripe.js', async () => {
    mocks.loadStripe.mockResolvedValue(null);
    await expect(openCardFields(registration, 'light')).rejects.toThrow('did not load');
  });
});

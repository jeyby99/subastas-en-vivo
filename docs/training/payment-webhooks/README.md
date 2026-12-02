# GPW 17 Payment webhooks

A webhook is an incoming HTTP callback sent when a provider event occurs. Polling asks repeatedly for the latest state. WebSocket maintains a connection for live messages. For a payment, the provider's verified event should drive the state transition rather than a browser redirect.

Sandbox exercise: point Stripe CLI at a local test receiver using `stripe listen --forward-to localhost:8080/webhooks/stripe`. Put the listener signing secret in the receiver's environment. Trigger `stripe trigger payment_intent.succeeded` in the test environment. On receipt use the SDK to verify Stripe-Signature against the raw body before parsing. Save the event ID under a uniqueness constraint, match the provider reference, amount and currency to the local payment, and apply an allowed transition transactionally. A duplicate returns a successful acknowledgement without applying the change twice. Test an invalid signature, an unknown payment and duplicate delivery. These are exercise steps for a future receiver.

Source: [Stripe webhooks](https://docs.stripe.com/webhooks).

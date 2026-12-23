# Full flow in Insomnia

`full-flow.insomnia.yaml` is the [full flow of Postman](../postman/README.md#full-flow-from-sign-in-to-payment), from sign-in to payment, for Insomnia (GPW-220).

1. In Insomnia: **Import > URL**, and paste `https://raw.githubusercontent.com/jeyby99/subastas-en-vivo/dev/docs/api/insomnia/full-flow.insomnia.yaml`.
2. Choose the environment: **Local** needs `docker compose -f infra/compose.local.yml up --build -d`; **QA** needs nothing. **PROD** is there to read one request by hand: the flow stops, because it creates users and an auction. Leave `testPassword` empty: each run makes a random password.
3. Run the folder **Full flow** with the Collection Runner, in order. It takes about 90 seconds, and every test must be green.

It differs from Postman in one point: Insomnia stops a script after 30 seconds, so three extra steps share the wait for the closing. Do not import the Postman file in Insomnia, because its single wait of 79 seconds fails. When the Postman flow changes, change this file in the same pull request.

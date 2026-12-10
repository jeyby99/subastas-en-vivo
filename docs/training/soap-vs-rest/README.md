# SOAP vs REST

Study notes for Jira task **GPW-137** (Sprint 3, epic E1 Technology training). Owner: Steven. Reviewer: Joel.

## The two options in one sentence

- **SOAP** is a messaging **protocol**: every call is an XML envelope sent (usually by HTTP POST) to one endpoint, and the operations and types are described in a WSDL contract.
- **REST** is an **architectural style**: the API exposes resources with URLs, uses the HTTP methods and status codes with their standard meaning, and is usually described with OpenAPI.

## SOAP

### Envelope

A SOAP message is an XML document with a fixed structure (W3C, 2007a):

```xml
<soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
  <soap:Header>
    <!-- optional: security tokens, transaction or routing data -->
  </soap:Header>
  <soap:Body>
    <NumberToWords xmlns="http://www.dataaccess.com/webservicesserver/">
      <ubiNum>125</ubiNum>
    </NumberToWords>
  </soap:Body>
</soap:Envelope>
```

- **Envelope**: the root element; its namespace says the SOAP version (1.1 above, 1.2 uses `http://www.w3.org/2003/05/soap-envelope`).
- **Header**: optional blocks for infrastructure concerns. WS-Security, for example, puts signatures and tokens here, so the message is protected even after it leaves HTTPS.
- **Body**: the operation and its parameters, or the response.

### WSDL and the contract

The WSDL (Web Services Description Language) is an XML document that defines the types (XML Schema), the operations with their input and output messages, the binding to SOAP and HTTP, and the address of the service (W3C, 2007b). Tools such as `wsimport` (Java) or `svcutil` (.NET) generate client classes from it, so a type mismatch fails at compile time. The contract is **mandatory and comes first**.

### Errors

A failed call answers with a `soap:Fault` element inside the body, with a code (`Client`/`Sender` or `Server`/`Receiver`) and a text. Over HTTP the status is usually `500` for every fault, so the client must read the XML to know what happened.

## REST

- **Resources and URLs**: `GET /api/auctions/{id}`, `POST /api/auctions/{id}/bids`. The URL names the thing; the HTTP method says what to do with it (Fielding, 2000).
- **HTTP semantics**: `GET` is safe and cacheable, `PUT` and `DELETE` are idempotent, and the status code carries the result class (`201`, `404`, `409`) (Fielding, Nottingham, & Reschke, 2022).
- **Format**: usually JSON, but REST does not fix one.
- **Contract**: optional in the style itself. In practice it is written in OpenAPI, a YAML or JSON document that tools can use to generate clients, documentation (Swagger UI) and tests (OpenAPI Initiative, 2021).
- **Errors**: the status code plus a body. Live Auctions uses one shape, `{ code, message, params }`, for example `409 BID_TOO_LOW` with `params.minimum` (`docs/api/openapi.yaml`).

## Side by side

| Criterion | SOAP | REST (with OpenAPI) |
|---|---|---|
| Kind | Protocol (W3C standard) | Architectural style |
| Message format | XML only | Any; JSON in practice |
| Endpoints | One URL per service; the operation is inside the body | One URL per resource; the operation is the HTTP method |
| Contract | WSDL, mandatory | OpenAPI, optional but usual |
| Errors | `soap:Fault`, usually HTTP `500` | HTTP status code plus an error body |
| Caching | Not by HTTP (everything is `POST`) | HTTP caching on `GET` |
| Security | HTTPS, plus WS-Security inside the message | HTTPS, plus tokens in headers (OAuth 2.0, JWT) |
| Transactions and reliability | WS-AtomicTransaction, WS-ReliableMessaging | Designed by hand (for example, idempotency keys) |
| Size and speed | Larger messages, XML parsing | Smaller messages, simple parsing |
| Browser and mobile clients | Awkward (XML, one endpoint) | Natural (`fetch`, JSON) |
| Typical users | Banks, government, ERP and older enterprise systems | Public APIs, web and mobile apps |

## How it applies to Live Auctions

- **Our API is REST.** The web, Android and desktop apps are JavaScript clients, the realtime part uses STOMP over WebSocket, and the contract is in `docs/api/openapi.yaml`. SOAP would add XML parsing to the browser and lose HTTP caching on the auction list, for no gain.
- **We still meet SOAP-like guarantees by hand.** The `Idempotency-Key` header on bids gives safe retries (ADR-0002), the way WS-ReliableMessaging would, and the error codes give typed errors, the way faults do.
- **When SOAP would fit here:** if Live Auctions had to integrate with a provider that only offers a WSDL, such as a government tax service or an older bank. The API would call it from an outbound adapter (hexagonal architecture, ADR-0003), so the SOAP details would not leak into the domain.

## Try it

The Postman collection of GPW-136 (`docs/api/postman/live-auctions.postman_collection.json`) has a folder *SOAP example* with one request to the public `NumberConversion` service of DataFlex (operation `NumberToWords`). Run it next to `GET /api/auctions` to compare the two styles: one URL and an XML envelope in the body, against a resource URL and JSON.

## References

- Fielding, R. T. (2000). *Architectural styles and the design of network-based software architectures* [Doctoral dissertation, University of California, Irvine]. https://ics.uci.edu/~fielding/pubs/dissertation/top.htm
- Fielding, R., Nottingham, M., & Reschke, J. (Eds.). (2022). *HTTP semantics* (RFC 9110). IETF. https://www.rfc-editor.org/rfc/rfc9110
- OpenAPI Initiative. (2021). *OpenAPI specification* (Version 3.1.0). https://spec.openapis.org/oas/v3.1.0
- W3C. (2007a). *SOAP version 1.2 part 1: Messaging framework* (2nd ed.). https://www.w3.org/TR/soap12-part1/
- W3C. (2007b). *Web Services Description Language (WSDL) version 2.0 part 1: Core language*. https://www.w3.org/TR/wsdl20/

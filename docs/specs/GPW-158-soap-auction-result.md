# GPW-158 — Give the result of an auction to partner systems over SOAP

| Field | Value |
|---|---|
| Status | Approved |
| Owner | Julián Guevara |
| Reviewer | Steven Morales |
| Approved by and date | Steven Morales, 2026-12-31 ([#371](https://github.com/jeyby99/subastas-en-vivo/pull/371)). The owner is the Product Owner of Sprint 5, so the reviewer approves this spec |
| Changed after the approval | 2026-12-31, from the review of #371: the path of SOAP written in another way does not exist (criterion 11) |
| Jira | GPW-158 (US-49) |
| Requirements | Research Task, unit 3; Implementation Task (SOAP module); the study of GPW-137 |

## Context

The course asks for one SOAP endpoint of our own. Until now the project only calls a public one from Postman, for the study [SOAP vs REST](../training/soap-vs-rest/README.md).

A partner with an older system, such as an accounting program, needs one answer: how did this auction end, and for how much? It reads a WSDL and sends XML. This task gives it that answer, with the data that `GET /api/auctions/{id}` already makes public.

## Domain model (DDD)

- **Bounded context:** Bidding. The endpoint is a new inbound adapter, next to the REST one.
- **Aggregate and entities touched:** the `Auction` aggregate, only to read it, through `GetAuctionUseCase`. The domain and the use cases do not change.
- **Invariants this task must protect:**
  1. SOAP and REST never give different results: both use the same use case, so also the same cache and replica (GPW-148, GPW-227).
  2. SOAP gives nothing that REST keeps private: no e-mails and no payment deadline (GPW-85).
  3. A wrong SOAP request never looks like a failure of the API in the alarms (GPW-91).
- **Domain events published or consumed:** none.
- **New terms:** none.

## Acceptance criteria

1. **Given** the WSDL at `/api/soap/auctions.wsdl`, **then** it has the operation `GetAuctionResult`, its three messages and the address of the service.
2. **Given** an auction that was paid, **when** a partner asks for its result, **then** the answer has the status `CLOSED`, the outcome `SOLD`, the final price, the winner and the payment status `SUCCEEDED`.
3. **Given** an auction that closed without bids, **then** the outcome is `CLOSED_WITHOUT_SALE`, without price, winner or payment.
4. **Given** an open auction, **then** the status is `OPEN` and the outcome `PENDING`. It is not an error: the partner asks again after `closesAt`.
5. **Given** an identifier that no auction has, **then** the answer is a `Client` fault with the code `NOT_FOUND`.
6. **Given** a request that does not follow the contract, **then** the answer is a `Client` fault with the code `VALIDATION_ERROR`, and no query is made.
7. **Given** an unexpected error, **then** the answer is a `Server` fault with the code `INTERNAL_ERROR` and without details. The error is in the log.
8. **Given** a message that cannot be read, such as one with a document type (`DOCTYPE`), one for SOAP 1.2 or one over 64 KB, **then** the answer is HTTP `400`, no external file or address is read, and the log has no error.
9. **Given** more than 100 reads in a minute from one host, REST and SOAP together, **then** the next one gets `429`, where the request limits are on (GPW-226).
10. **Given** the Postman collection, **then** it reads the WSDL, asks for a result and checks the two `Client` faults, also in CI.
11. **Given** the path of SOAP written in another way, such as `/api/%73oap`, `/api//soap` or `/api/soap;a=b`, **then** the answer is HTTP `404`, the alarm counts no failure and the log has no error.

## Contract

`apps/api/src/main/resources/soap/auctions.xsd` is the only source. The WSDL and the Java classes are generated from it.

| Interface | Change |
|---|---|
| `POST /api/soap` | New, public. SOAP 1.1, document/literal, one operation: `GetAuctionResult` |
| `GET /api/soap/auctions.wsdl` | New, public |
| `APP_SOAP_ADDRESS` | New, optional. The public address of the service, written in the WSDL |
| REST, STOMP and database | None |

| Element | Content |
|---|---|
| `GetAuctionResultRequest` | `auctionId`, a UUID |
| `GetAuctionResultResponse` | `auctionId`, `title`, `status`, `outcome`, `closesAt`, and, only when they exist, `finalPrice` in US dollars, `winner` (`id`, `displayName`) and `paymentStatus` |
| `GetAuctionResultFault` | `code` and `message`, in the detail of the fault. The codes are the ones of REST |

```xml
<soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
  <soap:Body>
    <GetAuctionResultRequest xmlns="urn:live-auctions:auctions:v1">
      <auctionId>7f3f7c1e-52a8-4f0a-9a55-6f3b1a0c9d21</auctionId>
    </GetAuctionResultRequest>
  </soap:Body>
</soap:Envelope>
```

## Decisions

**Under `/api/`.** Nginx, CloudFront and the API Gateway send only `/api/*` to the API, so no route changes in AWS. QA and PROD only need the property `APP_SOAP_ADDRESS`.

**Public, as in REST.** The answer has only data that anyone can read today. A partner who needs private data will need credentials, and that is another story.

**A fault is HTTP `500`, also when the client is wrong.** SOAP 1.1 says so, and older clients expect it. But the alarm of GPW-91 counts every `500` as a failure of the API, so anyone could start it with wrong requests. The meter of that alarm leaves the SOAP route out. A real failure is still an error in the log, which goes to Sentry.

**The path of SOAP has only one form.** The server decodes `/api/%73oap` and takes it to SOAP, but Spring Security compares the path as it arrived and fails with an HTTP `500` of the API. Anyone could start the alarm with it, and the request limits run later. So a filter answers `404` before Spring Security. The rest of the API does not have this problem: only SOAP has its own servlet.

**The contract is the XSD, and the code is generated.** It is what the project does with gRPC (GPW-157): the contract and the code cannot say different things.

**A message that is not SOAP gets HTTP `400`.** Spring Web Services answers `500` and writes an error in the log. Anyone could fill the log and the alerts of Sentry that way.

**SOAP counts as a read in the request limits.** Every SOAP request is a `POST`, and the limit of reads only looks at `GET`. Without this rule, SOAP would be a way around the limit.

## Plan

1. Contract: the XSD, and the Maven plugin that generates the classes.
2. `auction/adapter/in/soap`: the endpoint, the faults and the configuration of Spring Web Services.
3. The two public routes in `SecurityConfiguration`, the read limit and the meter of the alarm.
4. Postman, and the comparison with REST in the study of GPW-137.

**Risks**

- **The Docker build.** The dependencies are downloaded before the code is copied. The XSD must be there too, or the plugin has nothing to generate.
- **XML attacks.** External entities and entity expansion are the known ones. Criterion 8 has its own test.
- **The address in the WSDL** comes from the request, and CloudFront changes it for the one of the server. QA and PROD need `APP_SOAP_ADDRESS`. In the local stack, read the WSDL from the API (8081): behind Nginx (8080) it loses the port.

## Tasks

- [x] Contract and generated classes
- [x] Endpoint, faults, limits and alarm, with their tests
- [x] Postman and the comparison with REST
- [x] `404` for the path written in another way

## Test plan

| Criterion | How it is verified | Type |
|---|---|---|
| 1 to 6 and 8 | HTTP calls to the real port, with PostgreSQL in Docker | Integration |
| 2 to 4 | The same auction read by REST and by SOAP gives the same values | Integration |
| 7 | `SoapFaultsTest`: an unexpected exception gives a `Server` fault without its message | Unit |
| 9 | `RequestLimitFilterTest` | Unit |
| Invariant 3 | A fault does not change the server errors that the alarm counts | Integration |
| 10 | Newman against the local stack, and in CI | API test |
| 11 | Ten forms of the path, with `GET` and `POST`, on the real port | Integration |

## Out of scope

- Other operations, and any operation that writes.
- WS-Security, credentials for partners and SOAP 1.2.
- A screen: the client is another system.

## Open questions for the Product Owner

None.

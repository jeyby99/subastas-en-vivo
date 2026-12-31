# Architecture of the embeddings and the assistant

Jira: GPW-153. Spec: [GPW-153-search-assistant.md](../specs/GPW-153-search-assistant.md). Classes and ports: [hexagonal-ports.md](hexagonal-ports.md#assistant).

An *embedding* is a list of 768 numbers that represents the meaning of a text. Two texts with a similar meaning have similar lists, so "algo para pedalear" is close to "Bicicleta de montaña" without a word in common. *RAG* (retrieval-augmented generation) means that the language model writes its answer only with passages that we found first.

## Containers

```mermaid
flowchart LR
    P[Browser, app or Swagger] -->|text, with a token| API[Spring Boot API]
    API -->|price, status and bids| DB[(PostgreSQL<br/>primary and replica)]
    API -->|closest vectors| V[(PostgreSQL 17 with pgvector<br/>a copy, only vectors and ids)]
    API -->|texts, never data of a user| G[/Google Gemini<br/>embeddings and language model/]
```

The vectors have their own database because `postgres:17-alpine`, the image of QA and PROD, has no pgvector. It has no title, price or status: only the collection, the id, a fingerprint and the vector. Losing it loses nothing.

## Preparing the vectors

```mermaid
sequenceDiagram
    participant A as Auction module
    participant W as AssistantWorker (its own thread)
    participant G as Gemini
    participant V as pgvector
    A->>W: auction published
    Note over A: the publication already answered
    W->>G: title and description
    G-->>W: 768 numbers
    W->>V: save the id, the fingerprint and the vector
    A->>W: auction closed
    W->>V: remove the id
    loop every 5 minutes, and at the start
        W->>V: which fingerprints are saved?
        W->>G: only the texts that are missing or changed
        W->>V: save the new ones, remove the closed ones
    end
```

- The worker is not a thread of Spring's scheduler. That scheduler has one thread and closes the auctions every second: a slow provider there would stop the closings.
- The fingerprint is a SHA-256 of the model, the title and the text. A restart asks the provider for nothing, and a change of model prepares everything again, because the vectors of two models cannot be compared.
- What fails in one round is repaired in the next one.

## Searching

```mermaid
sequenceDiagram
    actor B as Buyer
    participant API
    participant G as Gemini
    participant V as pgvector
    participant Q as Auction queries
    B->>API: POST /api/assistant/auction-search
    API->>G: embedding of the text
    API->>Q: open auctions
    API->>V: the 10 closest among those ids
    API-->>B: the auctions, as the queries gave them
```

The vector database only gives the order. The price and the status come from the auction queries, so a result is never out of date, and an auction that closed a second ago is not in it. The search does not use the language model: the titles are written by users and could have instructions.

## Answering a question

```mermaid
flowchart TD
    Q[Question] --> E[Embedding of the question]
    E --> R[The 4 closest rules]
    R --> D{Is one close enough?}
    D -->|No| N[answered: false<br/>the language model is not called]
    D -->|Yes| M[The language model writes an answer<br/>only with those rules]
    M --> C{Are its sources among<br/>the rules that we sent?}
    C -->|No| N
    C -->|Yes| OK[The answer and its sources]
```

The API checks the sources, not the model. An invented rule is removed, and without a real source there is no answer. This is also the protection against a question with instructions: the worst result is a sentence that comes with a real rule next to it.

## When something fails

| What fails | What the person sees | The rest of the API |
|---|---|---|
| No settings, as in QA and PROD today | `503 ASSISTANT_UNAVAILABLE` | Nothing of the assistant is created |
| Gemini is full: it answers `503` | The answer, if a second call one second later works. If not, `503` | The same as in the next row |
| Gemini refuses or does not answer in 15 seconds | `503` | Publishing, bidding and closing do not wait for it |
| The vector database is stopped or frozen | `503` after about 4 seconds | The same |
| One person used their 20 of the day | `429` with `Retry-After`, only for that person | The same |
| Everybody together used the 100 of the day | `429` with `Retry-After` | The same |

`AssistantIntegrationTest` proves each row with a real pgvector and a fake Gemini.

## Decisions

| Decision | Reason | What would change it |
|---|---|---|
| Exact comparison, without an HNSW index | There are hundreds of auctions: it is fast and never misses one | Tens of thousands of open auctions |
| One passage for each rule | A rule is short, and its code is the source that the person sees | Longer documents, which need to be cut in parts |
| The limits of the day live in memory | One instance, and they protect a free tier | Several instances: count in Valkey |
| One person uses a fifth of the limit of the day | At least five people are needed to use all of it | More people than one classroom: raise both limits |
| The maximum distance is a setting | It depends on the embedding model | The evaluation with 20 questions decides its value |

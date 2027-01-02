# Ports and adapters of the API, as built

Jira: GPW-228. The real input ports, services, output ports and adapters of `apps/api`, module by module, taken from the code of `dev` on 2026-12-22 and updated by GPW-227. The rules that keep this shape are in [ADR-0003](adr/0003-hexagonal-api.md) and are checked on every build by `HexagonalArchitectureTest`. Since GPW-227 (ADR-0007) the auction module separates commands and queries: queries use only the port `AuctionQueries`, and commands never use it. With `APP_READ_DATASOURCE_URL` the queries read a replica of the database, and the primary when it does not answer. With `APP_VALKEY_URL` (GPW-148) a cache sits in front of them, and the events clear it before they go out. With `APP_MONGODB_URI` (GPW-149) the same events also go to the audit trail in MongoDB. With the settings of the assistant (GPW-153) they also keep its vectors up to date. `AuctionEventsInOrder` calls the listeners in this order: cache, screens, audit trail, search. Without a variable, its adapter does not exist and the rest stays the same.

How to read the diagrams: on the left, the inbound adapters (who calls); in the middle, the input ports (interfaces) and the service that implements them; on the right, the output ports and the adapter that implements each one. Arrows go in the direction of the call.

## Auction

```mermaid
flowchart LR
    subgraph IN[Inbound adapters]
        AC[AuctionController]
        BC[BidController]
        GQL[CatalogGraphQlController]
        CS[ClosingScheduler]
        ATC[AuditTrailController]
        ASC[AuctionSearchController]
        ISC[ItemSuggestionController]
        AIX[AuctionIndexer]
    end
    subgraph APP[Application]
        LA([ListAuctionsUseCase])
        GA([GetAuctionUseCase])
        PA([PublishAuctionUseCase])
        PB([PlaceBidUseCase])
        BH([BidHistoryUseCase])
        LB([LatestBidsUseCase])
        CA([CloseAuctionUseCase])
        CU([CurrentAuctionUseCase])
        GAT([GetAuditTrailUseCase])
        SBM([SearchByMeaningUseCase])
        IXA([IndexAuctionsUseCase])
        SIT([SuggestItemTextUseCase])
        ACS[AuctionCommandService]
        AQS[AuctionQueryService]
        BS[BiddingService]
        CLS[ClosingService]
        ATS[AuditTrailService]
        SMS[SearchByMeaningService]
        SIS[SuggestItemTextService]
    end
    subgraph OUT[Output ports and adapters]
        AQ([AuctionQueries]) --> CAQ[CachedAuctionQueries]
        CAQ --> RFQ[ReplicaFirstAuctionQueries]
        CAQ -->|after a change| AQA
        RFQ --> RAQ[ReplicaAuctionQueries]
        RFQ --> AQA[AuctionQueryAdapter]
        AR([AuctionRepository]) --> APA[AuctionPersistenceAdapter]
        BR([BidRepository]) --> BPA[BidPersistenceAdapter]
        RB([RejectedBids]) --> JRB[JdbcRejectedBids]
        CN([ClosingNotices]) --> N8N[N8nClosingNotices]
        TX([Transactions]) --> ST[SpringTransactions]
        AE([AuctionEvents]) --> AEO[AuctionEventsInOrder]
        AEO -->|first| CCE[CacheClearingAuctionEvents]
        AEO -->|second| SAE[StompAuctionEvents]
        AEO -->|third| AAE[AuditingAuctionEvents]
        AEO -->|fourth| AIX
        AAE --> AT([AuditTrail]) --> MAT[MongoAuditTrail]
        PH([PaymentHistory]) --> JPH[JdbcPaymentHistory, payment module]
        WP([WinnerPayments]) --> CWO[ChargeWinnerOnClose, payment module]
        CN([ClosingNotices]) --> GCN[GrpcClosingNotices]
    end
    AC --> LA & GA & PA
    ATC --> GAT
    ASC --> SBM
    ISC --> SIT
    AIX -->|its own thread| IXA
    BC --> PB & BH
    GQL --> LA & GA & LB
    CS --> CA
    LA & GA & BH & LB -.-> AQS
    PA & CU -.-> ACS
    PB -.-> BS
    CA -.-> CLS
    GAT -.-> ATS
    SBM & IXA -.-> SMS
    SIT -.-> SIS
    AQS --> AQ
    ACS --> AR & TX & AE
    BS --> AR & BR & RB & TX & AE
    CLS --> AR & BR & TX & AE & WP & CN
    ATS --> AR & PH & AT
    SMS --> LA & PIX[PassageIndex, assistant module]
    SIS --> PHD([PhotoDescriber]) & DL[DailyLimit, assistant module]
    CAQ & CCE --> VK[(Valkey)]
    MAT -->|its own thread| MDB[(MongoDB)]
    RAQ --> RDB[(PostgreSQL read replica)]
    N8N --> WF[/n8n workflow, only local/]
    AQA & APA & BPA & JRB --> DB[(PostgreSQL, primary)]
    SAE --> WS[/STOMP clients/]
    GCN --> NS[/Notification service, gRPC/]
```

## Payment

```mermaid
flowchart LR
    subgraph IN[Inbound adapters]
        CWO[ChargeWinnerOnClose]
        PRS[PaymentRetryScheduler]
        SWC[StripeWebhookController]
    end
    subgraph APP[Application]
        CW([ChargeWinnerUseCase])
        CP([ConfirmPaymentUseCase])
        CWS[ChargeWinnerService]
        CPS[ConfirmPaymentService]
        VC([VerifyCardUseCase])
        VCS[VerifyCardService]
        REC[PaymentRecovery]
        ER([EndRecoveryUseCase])
        ERS[EndRecoveryService]
    end
    subgraph OUT[Output ports and adapters]
        PP([PaymentProvider]) --> SPP[StripePaymentProvider or DisabledPaymentProvider]
        PAT([PaymentAttempts]) --> JPS[JdbcPaymentStore]
        PE([ProviderEvents]) --> JPS
        ASE([AuctionSettlement]) --> JPS
        PC([PaymentCards]) --> JPC[JdbcPaymentCards]
        WP([WinnerPayments, auction module])
        PN([PaymentNotifications]) -->|first| ASN[AuctionStatusNotifier]
        PN -->|second| PAU[PaymentAudit]
        DN([DeclineNotices]) --> NDN[N8nDeclineNotices]
        PAU --> PH([PaymentHistory, auction module]) --> JPH[JdbcPaymentHistory]
        TX([Transactions, auction module]) --> ST[SpringTransactions]
    end
    CWO --> CW
    PRS --> CW & ER
    SWC --> CP & VC
    CW -.-> CWS
    CP -.-> CPS
    VC -.-> VCS
    ER -.-> ERS
    CWS --> PP & PAT & TX
    CPS --> PE & PAT & ASE & PN & TX & REC & WP & DN
    VCS --> PE & PC & PAT & ASE & PN & TX & REC & WP
    REC --> PAT & PC
    ERS --> PAT & ASE & PN & TX
    WP -->|the next charge| CWO
    SPP --> STRIPE[/Stripe/]
    JPS & JPC & JPH --> DB[(PostgreSQL)]
    ASN --> AUC[auction CurrentAuctionUseCase and AuctionEvents]
    PAU --> AUT[auction CurrentAuctionUseCase and AuditTrail]
    NDN --> WF[/n8n workflow, only local/]
```

## User

```mermaid
flowchart LR
    subgraph IN[Inbound adapters]
        AUC[AuthController]
    end
    subgraph APP[Application]
        RU([RegisterUseCase])
        LU([LoginUseCase])
        CU([CurrentUserUseCase])
        US[UserService]
    end
    subgraph OUT[Output ports and adapters]
        UA([UserAccounts]) --> UAA[UserAccountsAdapter]
        PH([PasswordHasher]) --> BCR[BCryptPasswordHasher]
        TI([TokenIssuer]) --> JWT[JwtTokenIssuer]
        LAT([LoginAttempts]) --> SLA[SharedLoginAttempts]
        SLA -->|without Valkey| IML[InMemoryLoginAttempts]
    end
    AUC --> RU & LU & CU
    RU & LU & CU -.-> US
    US --> UA & PH & TI & LAT
    UAA --> DB[(PostgreSQL)]
    SLA --> VK[(Valkey)]
```

## Assistant

Only with its settings (GPW-153); `GeminiPhotoDescriber` (GPW-152) needs only the key and the model. How the vectors are prepared and used: [embeddings.md](embeddings.md).

```mermaid
flowchart LR
    subgraph IN[Inbound adapters]
        ASQ[AssistantController]
        RIX[RulesIndexer]
    end
    subgraph APP[Application]
        AAU([AskAssistantUseCase])
        PRU([PrepareRulesUseCase])
        AQU[AnswerQuestionService]
        PIX[PassageIndex]
        DL[DailyLimit]
    end
    subgraph OUT[Output ports and adapters]
        RU([Rules]) --> RF[RulesFile]
        EM([Embeddings]) --> GE[GeminiEmbeddings]
        LM([LanguageModel]) --> GL[GeminiLanguageModel]
        PHD([PhotoDescriber, auction module]) --> GPD[GeminiPhotoDescriber]
        VS([VectorStore]) --> PVS[PgVectorStore]
    end
    ASQ --> AAU
    RIX -->|its own thread| PRU
    AAU & PRU -.-> AQU
    AQU --> RU & EM & LM & DL & PIX
    PIX --> EM & VS
    GE & GL & GPD --> GEM[/Google Gemini/]
    PVS --> PGV[(PostgreSQL with pgvector)]
```

## Between modules

| From | To | Through | Why it is allowed |
|---|---|---|---|
| Auction (`N8nClosingNotices`) | User | User's input port `CurrentUserUseCase` | The e-mail of a closed auction needs the addresses of the seller and the winner, and the auction module does not keep them (GPW-154) |
| Auction (`ClosingService`) | Payment | Auction's output port `WinnerPayments`, implemented by payment's `ChargeWinnerOnClose` | The auction module says "charge this winner" without knowing Stripe |
| Auction (`AuditTrailService`) | Payment | Auction's output port `PaymentHistory`, implemented by payment's `JdbcPaymentHistory` | The trail is complete only when it has each payment attempt with an answer |
| Payment (`AuctionStatusNotifier`) | Auction | Auction's input port `CurrentAuctionUseCase` and output port `AuctionEvents` | A payment result is announced with the same status event as a closing |
| Auction (`BiddingService`) | Payment | Auction's output port `UnpaidPurchases`, implemented by payment's `JdbcPendingPayments` | A declined winner cannot bid (GPW-86) |
| User (`UserService`) | Payment | User's output port `PendingPayments`, implemented by the same class | `GET /api/auth/me` tells what the user must pay |
| Payment (`ConfirmPaymentService`, `VerifyCardService`) | Auction | Auction's output port `WinnerPayments`, implemented by payment itself | The next charge of a declined purchase (GPW-85) goes out on the same threads as the first one |
| Payment (`PaymentAudit`) | Auction | Auction's input port `CurrentAuctionUseCase` and output port `AuditTrail` | The payment is part of the story of the auction |
| Payment (`N8nDeclineNotices`) | Auction, user | Input ports `CurrentAuctionUseCase` and `CurrentUserUseCase` | The e-mail of a declined charge has the title and the address of the winner (GPW-85) |
| Payment (`ChargeWinnerService`, `ConfirmPaymentService`) | Auction | Auction's output port `Transactions` | One transaction helper for both modules, behind a port |
| Auction (`SearchByMeaningService`) | Assistant | Assistant's `PassageIndex` and `DailyLimit`, and its output port `Embeddings` | The search knows the auctions, and the assistant knows how to compare meanings and what was already spent today. The assistant never uses the auctions |
| Auction (`SuggestItemTextService`) | Assistant | Assistant's `DailyLimit` | The suggestion of a text from a photo (GPW-152) uses the same provider and key, so it shares the count of the day |
| Assistant (`GeminiPhotoDescriber`) | Auction | Auction's output port `PhotoDescriber` | The calls to Gemini, with the key, its limits of time and its errors, stay in one place (GPW-152) |
| Auction domain, user domain | Payment domain | `PaymentStatus` and `PaymentStep` | The auction and the account show the status of the payment, and the audit trail has each step |

The wiring of each module (which adapter goes behind each port) is in its configuration class: `AuctionConfiguration`, `PaymentConfiguration`, `UserConfiguration` and `AssistantConfiguration`.

# GPW 16 WebSocket and STOMP

The browser opens an HTTP upgrade to /ws. STOMP then defines how peers frame CONNECT, SUBSCRIBE, SEND and MESSAGE over that connection. A bid submission remains an authenticated REST action. After PostgreSQL commits, the server can publish a versioned event to /topic/auctions/{id}/price, and the broker fans it out to current subscribers. On reconnect, subscribe again and reconcile with a REST snapshot. Ignore old versions and refetch on gaps. Never treat a socket message as proof that an uncommitted bid was accepted.

Run the isolated Spring Boot demo with Java 17 and Apache Maven. From the repository root in PowerShell, run `mvn.cmd -f (Resolve-Path 'docs/training/stomp/demo/pom.xml').Path spring-boot:run`. Open http://127.0.0.1:8094 in two tabs, connect each and publish a sample event. Both tabs should show the new price. The demo uses in-memory messaging and a fixed auction, separate from production validation and storage.

Source: [Spring STOMP](https://docs.spring.io/spring-framework/reference/web/websocket/stomp.html).

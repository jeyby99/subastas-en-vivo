package com.liveauctions.api.auction.adapter.in.soap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import com.liveauctions.api.TestcontainersConfiguration;
import com.liveauctions.api.auction.adapter.in.soap.contract.FaultCode;
import com.liveauctions.api.auction.adapter.in.soap.contract.GetAuctionResultFault;
import com.liveauctions.api.auction.adapter.in.soap.contract.GetAuctionResultResponse;
import com.liveauctions.api.auction.adapter.in.soap.contract.Outcome;
import com.liveauctions.api.auction.adapter.in.soap.contract.PaymentStatus;
import com.liveauctions.api.auction.adapter.in.soap.contract.Status;
import com.liveauctions.api.auction.application.port.in.CloseAuctionUseCase;
import com.liveauctions.api.auction.application.port.in.PlaceBidUseCase;
import com.liveauctions.api.auction.application.port.out.AuctionRepository;
import com.liveauctions.api.auction.domain.Auction;
import com.liveauctions.api.auction.domain.Category;
import com.liveauctions.api.auction.domain.NewAuction;
import com.liveauctions.api.auction.domain.NewBid;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.xml.bind.JAXB;
import jakarta.xml.soap.MessageFactory;
import jakarta.xml.soap.SOAPBody;
import jakarta.xml.soap.SOAPFault;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.wsdl.Definition;
import javax.wsdl.Operation;
import javax.wsdl.PortType;
import javax.wsdl.Service;
import javax.wsdl.extensions.soap.SOAPAddress;
import javax.wsdl.factory.WSDLFactory;
import javax.xml.namespace.QName;
import javax.xml.transform.dom.DOMSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/** GPW-158: the SOAP endpoint as a partner calls it, over HTTP and against PostgreSQL in Docker. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class AuctionResultSoapTest {

    private static final String ENVELOPE = """
            <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
              <soap:Body>%s</soap:Body>
            </soap:Envelope>
            """;
    private static final String REQUEST = """
            <GetAuctionResultRequest xmlns="urn:live-auctions:auctions:v1"><auctionId>%s</auctionId></GetAuctionResultRequest>
            """;

    @LocalServerPort
    private int port;
    @Autowired
    private AuctionRepository auctions;
    @Autowired
    private PlaceBidUseCase bidding;
    @Autowired
    private CloseAuctionUseCase closing;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private MeterRegistry registry;

    private final HttpClient http = HttpClient.newHttpClient();
    private Auction auction;

    @BeforeEach
    void publish() {
        auction = auctions.create(createUser("Ana Seller"), new NewAuction("Camera <1950> & lens", "Good condition",
                Category.CAMERAS, new BigDecimal("120"), Instant.now().plus(2, ChronoUnit.HOURS), null));
    }

    private UUID createUser(String name) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into users (id, email, password_hash, display_name, city)
                values (?, ?, 'not-a-real-hash', ?, 'Quito')
                """, id, id + "@test.local", name);
        return id;
    }

    private void close() {
        jdbc.update("update auctions set closes_at = now() - interval '1 second' where id = ?", auction.id());
        closing.closeDueAuctions();
    }

    private HttpResponse<String> post(String contentType, String xml) throws Exception {
        return postTo("/api/soap", contentType, xml);
    }

    private HttpResponse<String> postTo(String path, String contentType, String xml) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", contentType)
                .POST(HttpRequest.BodyPublishers.ofString(xml)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String xml) throws Exception {
        return post("text/xml; charset=utf-8", xml);
    }

    private HttpResponse<String> get(String path) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static SOAPBody bodyOf(HttpResponse<String> response) throws Exception {
        return MessageFactory.newInstance().createMessage(null,
                new ByteArrayInputStream(response.body().getBytes(StandardCharsets.UTF_8))).getSOAPBody();
    }

    private GetAuctionResultResponse resultOf(UUID auctionId) throws Exception {
        HttpResponse<String> response = post(ENVELOPE.formatted(REQUEST.formatted(auctionId)));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type")).get().asString().startsWith("text/xml");
        return JAXB.unmarshal(new DOMSource(bodyOf(response).extractContentAsDocument()),
                GetAuctionResultResponse.class);
    }

    private void assertClientFault(HttpResponse<String> response, FaultCode code) throws Exception {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(500);
        SOAPFault fault = bodyOf(response).getFault();
        assertThat(fault.getFaultCodeAsQName().getLocalPart()).isEqualTo("Client");
        GetAuctionResultFault detail = JAXB.unmarshal(new DOMSource(fault.getDetail().getFirstChild()),
                GetAuctionResultFault.class);
        assertThat(detail.getCode()).isEqualTo(code);
        assertThat(detail.getMessage()).isEqualTo(fault.getFaultString()).isNotBlank();
    }

    /** Criterion 1, read with the library that WSDL tools use. */
    @Test
    void theWsdlHasTheOperationItsMessagesAndTheAddressOfTheService() throws Exception {
        Definition wsdl = WSDLFactory.newInstance().newWSDLReader()
                .readWSDL("http://localhost:" + port + "/api/soap/auctions.wsdl");

        PortType portType = (PortType) wsdl.getPortTypes().values().iterator().next();
        assertThat(portType.getOperations()).hasSize(1);
        Operation operation = portType.getOperation("GetAuctionResult", null, null);
        assertThat(operation.getInput().getMessage().getPart("GetAuctionResultRequest").getElementName())
                .isEqualTo(new QName(SoapConfiguration.NAMESPACE, "GetAuctionResultRequest"));
        assertThat(operation.getOutput().getMessage().getQName().getLocalPart()).isEqualTo("GetAuctionResultResponse");
        assertThat(operation.getFaults()).containsOnlyKeys("GetAuctionResultFault");
        Service service = (Service) wsdl.getServices().values().iterator().next();
        SOAPAddress address = (SOAPAddress) service.getPort("AuctionsSoap11").getExtensibilityElements().get(0);
        assertThat(address.getLocationURI()).isEqualTo("http://localhost:" + port + "/api/soap");
    }

    /** Criterion 2, and invariants 1 and 2. */
    @Test
    void aPaidAuctionHasTheSameResultAsInRest() throws Exception {
        UUID buyer = createUser("Luis Buyer");
        UUID bid = bidding.place(auction.id(), buyer, new NewBid(new BigDecimal("135.50"), "key-1")).bid().id();
        close();
        jdbc.update("update auctions set outcome = 'SOLD' where id = ?", auction.id());
        jdbc.update("""
                insert into payment_attempts (id, bid_id, attempt_number, status, amount, currency)
                values (?, ?, 1, 'SUCCEEDED', 135.50, 'usd')
                """, UUID.randomUUID(), bid);

        GetAuctionResultResponse result = resultOf(auction.id());

        assertThat(result.getAuctionId()).isEqualTo(auction.id().toString());
        assertThat(result.getTitle()).isEqualTo("Camera <1950> & lens");
        assertThat(result.getStatus()).isEqualTo(Status.CLOSED);
        assertThat(result.getOutcome()).isEqualTo(Outcome.SOLD);
        assertThat(result.getFinalPrice()).isEqualByComparingTo("135.50");
        assertThat(result.getWinner().getId()).isEqualTo(buyer.toString());
        assertThat(result.getWinner().getDisplayName()).isEqualTo("Luis Buyer");
        assertThat(result.getPaymentStatus()).isEqualTo(PaymentStatus.SUCCEEDED);

        String rest = get("/api/auctions/" + auction.id()).body();
        assertThat(result.getClosesAt().toGregorianCalendar().toInstant())
                .isEqualTo(Instant.parse(JsonPath.<String>read(rest, "$.closesAt")).truncatedTo(ChronoUnit.MILLIS));
        assertThat(JsonPath.<String>read(rest, "$.outcome")).isEqualTo(result.getOutcome().value());
        assertThat(JsonPath.<String>read(rest, "$.paymentStatus")).isEqualTo(result.getPaymentStatus().value());
        assertThat(post(ENVELOPE.formatted(REQUEST.formatted(auction.id()))).body())
                .doesNotContain("@test.local").doesNotContainIgnoringCase("deadline");
    }

    @Test
    void anAuctionWithoutBidsHasNoPriceWinnerOrPayment() throws Exception {
        close();

        GetAuctionResultResponse result = resultOf(auction.id());

        assertThat(result.getStatus()).isEqualTo(Status.CLOSED);
        assertThat(result.getOutcome()).isEqualTo(Outcome.CLOSED_WITHOUT_SALE);
        assertThat(result.getFinalPrice()).isNull();
        assertThat(result.getWinner()).isNull();
        assertThat(result.getPaymentStatus()).isNull();
    }

    @Test
    void anOpenAuctionIsPendingAndNotAnError() throws Exception {
        GetAuctionResultResponse result = resultOf(auction.id());

        assertThat(result.getStatus()).isEqualTo(Status.OPEN);
        assertThat(result.getOutcome()).isEqualTo(Outcome.PENDING);
        assertThat(result.getFinalPrice()).isNull();
        assertThat(result.getClosesAt().toGregorianCalendar().toInstant()).isAfter(Instant.now());
    }

    @Test
    void anUnknownAuctionIsAClientFault() throws Exception {
        assertClientFault(post(ENVELOPE.formatted(REQUEST.formatted(UUID.randomUUID()))), FaultCode.NOT_FOUND);
    }

    @Test
    void aRequestOutOfTheContractIsAClientFault() throws Exception {
        String id = auction.id().toString();
        assertClientFault(post(ENVELOPE.formatted(REQUEST.formatted("not-a-uuid"))), FaultCode.VALIDATION_ERROR);
        assertClientFault(post(ENVELOPE.formatted("<GetAuctionResultRequest xmlns='urn:live-auctions:auctions:v1'/>")),
                FaultCode.VALIDATION_ERROR);
        assertClientFault(post(ENVELOPE.formatted(REQUEST.formatted(id).replace("</auctionId>",
                "</auctionId><other>1</other>"))), FaultCode.VALIDATION_ERROR);
    }

    /** Invariant 3: HttpRequestMeter leaves out this route, so no 500 of SOAP may have another one. */
    @Test
    void aFaultIsNotCountedAsAFailureOfTheApi() throws Exception {
        long others = serverErrorsOutOfSoap();

        assertClientFault(post(ENVELOPE.formatted(REQUEST.formatted("not-a-uuid"))), FaultCode.VALIDATION_ERROR);
        post("text/xml", "this is not XML");
        post("application/soap+xml", ENVELOPE.formatted(REQUEST.formatted(auction.id())));

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(registry.find("http.server.requests")
                .tag("uri", "/api/soap").timers().stream().mapToLong(timer -> timer.count()).sum())
                .isGreaterThanOrEqualTo(3));
        assertThat(serverErrorsOutOfSoap()).isEqualTo(others);
    }

    /**
     * Invariant 3. Tomcat decodes these paths and takes them to the SOAP servlet, but Spring Security fails with them:
     * without SoapRoute the answer is a 500 of the API, with an error in the log, that no request limit stops.
     */
    @ParameterizedTest
    @ValueSource(strings = {"/api/%73oap", "/%61pi/soap", "/api/soa%70", "/api/%73oap/auctions.wsdl", "//api/soap",
            "/api//soap", "/api/x/../soap", "/api;a=b/soap", "/api/soap;a=b", "/api/soap;/auctions.wsdl"})
    void thePathOfSoapWrittenInAnotherWayDoesNotExist(String path, CapturedOutput output) throws Exception {
        long others = serverErrorsOutOfSoap();
        long notFound = requests("404");
        String xml = ENVELOPE.formatted(REQUEST.formatted(auction.id()));

        assertThat(postTo(path, "text/xml", xml).statusCode()).isEqualTo(404);
        assertThat(get(path).statusCode()).isEqualTo(404);

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(requests("404")).isEqualTo(notFound + 2));
        assertThat(serverErrorsOutOfSoap()).isEqualTo(others);
        assertThat(output).doesNotContain(" ERROR ");
    }

    private long requests(String status) {
        return registry.find("http.server.requests").tag("status", status).timers().stream()
                .mapToLong(timer -> timer.count()).sum();
    }

    private long serverErrorsOutOfSoap() {
        return registry.find("http.server.requests").timers().stream()
                .filter(timer -> timer.getId().getTag("status").startsWith("5"))
                .filter(timer -> !"/api/soap".equals(timer.getId().getTag("uri")))
                .mapToLong(timer -> timer.count()).sum();
    }

    /** Criterion 8. The entity points to a server of the test, which must not receive any call. */
    @Test
    void anExternalEntityIsNeverRead() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        HttpServer outside = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        outside.createContext("/", exchange -> {
            calls.incrementAndGet();
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write(auction.id().toString().getBytes(StandardCharsets.UTF_8));
            exchange.close();
        });
        outside.start();
        try {
            String xml = "<!DOCTYPE a [<!ENTITY e SYSTEM \"http://localhost:" + outside.getAddress().getPort() + "/\">]>"
                    + ENVELOPE.formatted(REQUEST.formatted("&e;"));

            HttpResponse<String> response = post(xml);

            assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
            assertThat(calls).hasValue(0);
        } finally {
            outside.stop(0);
        }
    }

    @Test
    void anEntityThatGrowsIsRejected() throws Exception {
        StringBuilder entities = new StringBuilder("<!ENTITY e0 \"0123456789\">");
        for (int i = 1; i < 10; i++) {
            entities.append("<!ENTITY e").append(i).append(" \"").append(("&e" + (i - 1) + ";").repeat(10)).append("\">");
        }

        HttpResponse<String> response = post("<!DOCTYPE a [" + entities + "]>"
                + ENVELOPE.formatted(REQUEST.formatted("&e9;")));

        assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
    }

    /** Without an error in the log, or anyone could fill it and the alerts of Sentry. */
    @Test
    void whatIsNotASoapRequestGetsAnHttpError(CapturedOutput output) throws Exception {
        assertThat(post("this is not XML").statusCode()).isEqualTo(400);
        assertThat(post(ENVELOPE.formatted("<Another xmlns='urn:live-auctions:auctions:v1'/>")).statusCode())
                .isEqualTo(404);
        assertThat(post("application/soap+xml", ENVELOPE.formatted(REQUEST.formatted(auction.id()))).statusCode())
                .isEqualTo(400);
        assertThat(post(ENVELOPE.formatted(REQUEST.formatted("1".repeat(70_000)))).statusCode()).isEqualTo(400);
        assertThat(get("/api/soap").statusCode()).isEqualTo(401);
        assertThat(output).doesNotContain(" ERROR ");
    }
}

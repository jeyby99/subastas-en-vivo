package com.liveauctions.api.auction.adapter.in.soap;

import com.liveauctions.api.auction.adapter.in.soap.contract.GetAuctionResultRequest;
import com.liveauctions.api.auction.adapter.in.soap.contract.GetAuctionResultResponse;
import com.liveauctions.api.auction.adapter.in.soap.contract.Outcome;
import com.liveauctions.api.auction.adapter.in.soap.contract.PaymentStatus;
import com.liveauctions.api.auction.adapter.in.soap.contract.Status;
import com.liveauctions.api.auction.adapter.in.soap.contract.Winner;
import com.liveauctions.api.auction.application.port.in.GetAuctionUseCase;
import com.liveauctions.api.auction.domain.Auction;
import java.time.Instant;
import java.util.UUID;
import javax.xml.datatype.DatatypeConfigurationException;
import javax.xml.datatype.DatatypeFactory;
import javax.xml.datatype.XMLGregorianCalendar;
import org.springframework.ws.server.endpoint.annotation.Endpoint;
import org.springframework.ws.server.endpoint.annotation.PayloadRoot;
import org.springframework.ws.server.endpoint.annotation.RequestPayload;
import org.springframework.ws.server.endpoint.annotation.ResponsePayload;

/**
 * Inbound SOAP adapter: the operation GetAuctionResult (GPW-158). It reads the auction with the use case of
 * {@code GET /api/auctions/{id}} and gives only a part of what that route makes public.
 */
@Endpoint
class AuctionResultEndpoint {

    private final GetAuctionUseCase getAuction;

    AuctionResultEndpoint(GetAuctionUseCase getAuction) {
        this.getAuction = getAuction;
    }

    @PayloadRoot(namespace = SoapConfiguration.NAMESPACE, localPart = "GetAuctionResultRequest")
    @ResponsePayload
    GetAuctionResultResponse getAuctionResult(@RequestPayload GetAuctionResultRequest request)
            throws DatatypeConfigurationException {
        Auction auction = getAuction.get(UUID.fromString(request.getAuctionId()));

        GetAuctionResultResponse result = new GetAuctionResultResponse();
        result.setAuctionId(auction.id().toString());
        result.setTitle(auction.title());
        result.setStatus(Status.fromValue(auction.status().name()));
        result.setOutcome(Outcome.fromValue(auction.outcome().name()));
        result.setClosesAt(dateTime(auction.closesAt()));
        result.setFinalPrice(auction.finalPrice());
        if (auction.winner() != null) {
            Winner winner = new Winner();
            winner.setId(auction.winner().id().toString());
            winner.setDisplayName(auction.winner().displayName());
            result.setWinner(winner);
        }
        if (auction.paymentStatus() != null) {
            result.setPaymentStatus(PaymentStatus.fromValue(auction.paymentStatus().name()));
        }
        return result;
    }

    private static XMLGregorianCalendar dateTime(Instant instant) throws DatatypeConfigurationException {
        return DatatypeFactory.newInstance().newXMLGregorianCalendar(instant.toString());
    }
}

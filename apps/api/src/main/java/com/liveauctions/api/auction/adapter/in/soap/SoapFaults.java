package com.liveauctions.api.auction.adapter.in.soap;

import com.liveauctions.api.auction.adapter.in.soap.SoapRequestValidator.InvalidRequestException;
import com.liveauctions.api.auction.adapter.in.soap.contract.FaultCode;
import com.liveauctions.api.auction.adapter.in.soap.contract.GetAuctionResultFault;
import com.liveauctions.api.auction.domain.AuctionNotFoundException;
import jakarta.xml.bind.JAXB;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.ws.soap.SoapFault;
import org.springframework.ws.soap.server.endpoint.AbstractSoapFaultDefinitionExceptionResolver;
import org.springframework.ws.soap.server.endpoint.SoapFaultDefinition;

/**
 * Turns every exception of a SOAP request into a fault: Client when the request is wrong, Server when the
 * API failed. The detail has the same codes as REST. An unexpected error only goes to the log.
 */
@Component
class SoapFaults extends AbstractSoapFaultDefinitionExceptionResolver {

    private static final Logger log = LoggerFactory.getLogger(SoapFaults.class);

    @Override
    protected SoapFaultDefinition getFaultDefinition(Object endpoint, Exception exception) {
        GetAuctionResultFault detail = detailOf(exception);
        boolean unexpected = detail.getCode() == FaultCode.INTERNAL_ERROR;
        if (unexpected) {
            log.error("Unexpected error in a SOAP request", exception);
        }
        SoapFaultDefinition fault = new SoapFaultDefinition();
        fault.setFaultCode(unexpected ? SoapFaultDefinition.SERVER : SoapFaultDefinition.CLIENT);
        fault.setFaultStringOrReason(detail.getMessage());
        return fault;
    }

    @Override
    protected void customizeFault(Object endpoint, Exception exception, SoapFault fault) {
        JAXB.marshal(detailOf(exception), fault.addFaultDetail().getResult());
    }

    private static GetAuctionResultFault detailOf(Exception exception) {
        GetAuctionResultFault detail = new GetAuctionResultFault();
        if (exception instanceof AuctionNotFoundException) {
            detail.setCode(FaultCode.NOT_FOUND);
            detail.setMessage("The auction does not exist.");
        } else if (exception instanceof InvalidRequestException) {
            detail.setCode(FaultCode.VALIDATION_ERROR);
            detail.setMessage(exception.getMessage());
        } else {
            detail.setCode(FaultCode.INTERNAL_ERROR);
            detail.setMessage("Something went wrong. Try again later.");
        }
        return detail;
    }
}

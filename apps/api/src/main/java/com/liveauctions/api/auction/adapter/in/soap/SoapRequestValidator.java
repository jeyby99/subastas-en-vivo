package com.liveauctions.api.auction.adapter.in.soap;

import org.springframework.stereotype.Component;
import org.springframework.ws.context.MessageContext;
import org.springframework.ws.soap.server.endpoint.interceptor.PayloadValidatingInterceptor;
import org.springframework.xml.xsd.XsdSchema;
import org.xml.sax.SAXParseException;

/** Stops a request that does not follow the XSD before it reaches the use case. */
@Component
class SoapRequestValidator extends PayloadValidatingInterceptor {

    SoapRequestValidator(XsdSchema auctionsSchema) {
        setXsdSchema(auctionsSchema);
    }

    /** SoapFaults writes the answer, as for every other error. */
    @Override
    protected boolean handleRequestValidationErrors(MessageContext messageContext, SAXParseException[] errors) {
        throw new InvalidRequestException();
    }

    static class InvalidRequestException extends RuntimeException {

        InvalidRequestException() {
            super("The request must have one auctionId, and it must be a UUID.");
        }
    }
}

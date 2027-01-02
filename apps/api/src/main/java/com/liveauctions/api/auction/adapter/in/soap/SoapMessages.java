package com.liveauctions.api.auction.adapter.in.soap;

import java.io.IOException;
import java.io.InputStream;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;
import org.springframework.ws.InvalidXmlException;
import org.springframework.ws.soap.SoapMessageCreationException;
import org.springframework.ws.soap.saaj.SaajSoapMessage;
import org.springframework.ws.soap.saaj.SaajSoapMessageFactory;

/**
 * Reads the SOAP messages. One that cannot be read, such as one with a DOCTYPE or for SOAP 1.2, is a mistake of
 * the client: with this exception it gets 400, and not 500 with an error in the log. The servlet of Spring Web
 * Services looks for this bean by its name.
 */
@Component("messageFactory")
class SoapMessages extends SaajSoapMessageFactory {

    SoapMessages() {
        // A request of the contract has less than 1 KB. The rest is for the headers of the partner.
        setMaxMessageSize(DataSize.ofKilobytes(64));
    }

    @Override
    public SaajSoapMessage createWebServiceMessage(InputStream input) throws IOException {
        try {
            return super.createWebServiceMessage(input);
        } catch (SoapMessageCreationException e) {
            throw new InvalidXmlException("The SOAP message cannot be read", e);
        }
    }
}

package com.liveauctions.api.auction.adapter.in.soap;

import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.ws.config.annotation.WsConfigurer;
import org.springframework.ws.server.EndpointInterceptor;
import org.springframework.ws.transport.http.WsdlDefinitionHandlerAdapter;
import org.springframework.ws.wsdl.wsdl11.DefaultWsdl11Definition;
import org.springframework.xml.xsd.SimpleXsdSchema;
import org.springframework.xml.xsd.XsdSchema;

/**
 * SOAP for partner systems (GPW-158), under the path of {@code spring.webservices.path}. The contract is
 * {@code soap/auctions.xsd}: the WSDL comes from it, and every request is checked against it.
 */
@Configuration(proxyBeanMethods = false)
class SoapConfiguration implements WsConfigurer {

    static final String NAMESPACE = "urn:live-auctions:auctions:v1";

    private final SoapRequestValidator validator;
    private final String publicAddress;

    SoapConfiguration(SoapRequestValidator validator, @Value("${app.soap.address}") String publicAddress) {
        this.validator = validator;
        this.publicAddress = publicAddress;
    }

    @Bean
    static XsdSchema auctionsSchema() {
        return new SimpleXsdSchema(new ClassPathResource("soap/auctions.xsd"));
    }

    /** The name of the bean is the name of the file: /api/soap/auctions.wsdl. */
    @Bean
    DefaultWsdl11Definition auctions(XsdSchema auctionsSchema) {
        DefaultWsdl11Definition wsdl = new DefaultWsdl11Definition();
        wsdl.setSchema(auctionsSchema);
        wsdl.setTargetNamespace(NAMESPACE);
        wsdl.setPortTypeName("Auctions");
        wsdl.setServiceName("AuctionsService");
        wsdl.setLocationUri(publicAddress.isBlank() ? "/api/soap" : publicAddress);
        return wsdl;
    }

    /** Without a public address, the WSDL has the one of the request. The servlet looks for the bean by its name. */
    @Bean
    WsdlDefinitionHandlerAdapter wsdlDefinitionHandlerAdapter() {
        WsdlDefinitionHandlerAdapter adapter = new WsdlDefinitionHandlerAdapter();
        adapter.setTransformLocations(publicAddress.isBlank());
        return adapter;
    }

    @Override
    public void addInterceptors(List<EndpointInterceptor> interceptors) {
        interceptors.add(validator);
    }
}

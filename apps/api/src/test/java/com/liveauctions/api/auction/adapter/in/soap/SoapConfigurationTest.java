package com.liveauctions.api.auction.adapter.in.soap;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.ws.transport.http.WsdlDefinitionHandlerAdapter;
import org.springframework.ws.wsdl.wsdl11.DefaultWsdl11Definition;
import org.springframework.xml.xsd.SimpleXsdSchema;

/** GPW-158: the address of the service in the WSDL, when the request has the one of the server. */
class SoapConfigurationTest {

    private static String wsdlWith(String publicAddress) throws Exception {
        SoapConfiguration configuration = new SoapConfiguration(null, publicAddress);
        SimpleXsdSchema schema = (SimpleXsdSchema) SoapConfiguration.auctionsSchema();
        schema.afterPropertiesSet();
        DefaultWsdl11Definition wsdl = configuration.auctions(schema);
        wsdl.afterPropertiesSet();
        WsdlDefinitionHandlerAdapter adapter = configuration.wsdlDefinitionHandlerAdapter();
        adapter.afterPropertiesSet();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/soap/auctions.wsdl");
        request.setServerName("server.internal");
        MockHttpServletResponse response = new MockHttpServletResponse();
        adapter.handle(request, response, wsdl);
        return response.getContentAsString();
    }

    @Test
    void theWsdlHasThePublicAddressWhenThereIsOne() throws Exception {
        assertThat(wsdlWith("https://auctions.example.test/api/soap"))
                .contains("location=\"https://auctions.example.test/api/soap\"").doesNotContain("server.internal");
    }

    @Test
    void withoutItTheWsdlHasTheAddressOfTheRequest() throws Exception {
        assertThat(wsdlWith("")).contains("location=\"http://server.internal:80/api/soap\"");
    }
}

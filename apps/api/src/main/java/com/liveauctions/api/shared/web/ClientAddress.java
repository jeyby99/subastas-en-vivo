package com.liveauctions.api.shared.web;

import jakarta.servlet.http.HttpServletRequest;

/**
 * The client IP that the request limits count (GPW-120, GPW-226). With
 * {@code server.forward-headers-strategy=native}, Tomcat reads {@code X-Forwarded-For} only from
 * private proxies such as our Nginx, which first replaces the address of Cloudflare or CloudFront with
 * the one of the visitor (#247). Behind the API Gateway, GatewayClientAddressFilter sets it. So the
 * remote address is the visitor and a client cannot fake it.
 */
public final class ClientAddress {

    private ClientAddress() {
    }

    public static String of(HttpServletRequest request) {
        return request.getRemoteAddr();
    }
}

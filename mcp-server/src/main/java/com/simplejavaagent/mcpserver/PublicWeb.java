package com.simplejavaagent.mcpserver;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.nio.charset.Charset;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.SystemDefaultDnsResolver;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.DefaultHttpRequestRetryStrategy;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.protocol.HttpClientContext;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.util.TimeValue;
import org.apache.hc.core5.util.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.stereotype.Component;

/**
 * Opens web addresses that a model or a web page chose, but only on the public internet. The check happens where
 * the connection looks up its address, so it also covers redirects, and a name cannot change its address in between.
 * The app has its own copy, for web pages that are added as documents: change both together.
 */
@Component
class PublicWeb {

    private static final int MAX_BYTES = 2_000_000;

    /** @param type content type without parameters, in lower case */
    record Page(URI address, String type, Charset charset, byte[] content) {
    }

    private final CloseableHttpClient http;

    @Autowired
    PublicWeb() {
        this(PublicWeb::isPublic);
    }

    PublicWeb(Predicate<InetAddress> allowed) {
        ConnectionConfig connections = ConnectionConfig.custom()
                .setConnectTimeout(Timeout.ofSeconds(4)).setSocketTimeout(Timeout.ofSeconds(8)).build();
        this.http = HttpClients.custom()
                .setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create()
                        .setDnsResolver(only(allowed)).setDefaultConnectionConfig(connections).build())
                .setDefaultRequestConfig(RequestConfig.custom()
                        .setResponseTimeout(8, TimeUnit.SECONDS).setMaxRedirects(5).build())
                .setRetryStrategy(new DefaultHttpRequestRetryStrategy(1, TimeValue.ofMilliseconds(300)))
                .setUserAgent("simple-java-agent/0.1")
                .disableCookieManagement()
                .build();
    }

    /** Lets a {@code RestClient} use the same connections, limits and address check. */
    HttpComponentsClientHttpRequestFactory requestFactory() {
        return new HttpComponentsClientHttpRequestFactory(http);
    }

    /** Downloads a page. Anything after the first {@value MAX_BYTES} bytes is left out. */
    Page get(String address) throws IOException {
        URI uri = parse(address);
        var context = HttpClientContext.create();
        return http.execute(new HttpGet(uri), context, response -> {
            if (response.getCode() != 200) {
                throw new IOException("the site answered with status " + response.getCode());
            }
            HttpEntity entity = response.getEntity();
            if (entity == null) {
                throw new IOException("the page is empty");
            }
            ContentType type = ContentType.parseLenient(entity.getContentType());
            byte[] content = entity.getContent().readNBytes(MAX_BYTES);
            var visited = context.getRedirectLocations();
            URI last = visited == null || visited.size() == 0 ? uri : visited.get(visited.size() - 1);
            return new Page(last, type == null ? "" : type.getMimeType().toLowerCase(Locale.ROOT),
                    type == null ? null : type.getCharset(), content);
        });
    }

    private static URI parse(String address) throws IOException {
        try {
            URI uri = new URI(address.strip());
            boolean web = "http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme());
            if (!web || uri.getHost() == null || uri.getUserInfo() != null) {
                throw new IOException("only full http and https addresses are allowed");
            }
            return uri;
        } catch (URISyntaxException e) {
            throw new IOException("the address is not valid", e);
        }
    }

    private static DnsResolver only(Predicate<InetAddress> allowed) {
        return new SystemDefaultDnsResolver() {
            @Override
            public InetAddress[] resolve(String host) throws UnknownHostException {
                InetAddress[] addresses = super.resolve(host);
                for (InetAddress address : addresses) {
                    if (!allowed.test(address)) {
                        throw new UnknownHostException(host + " is not on the public internet");
                    }
                }
                return addresses;
            }
        };
    }

    static boolean isPublic(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return false;
        }
        byte[] bytes = address.getAddress();
        int first = bytes[0] & 0xff;
        int second = bytes[1] & 0xff;
        int third = bytes[2] & 0xff;
        if (address instanceof Inet4Address) {
            return first != 0
                    && !(first == 100 && second >= 64 && second < 128) // Shared by internet providers.
                    && !(first == 192 && second == 0 && (third == 0 || third == 2))
                    && !(first == 198 && (second == 18 || second == 19)) // Network tests.
                    && !(first == 198 && second == 51 && third == 100)
                    && !(first == 203 && second == 0 && third == 113)
                    && first < 240;
        }
        // Global addresses start with 2 or 3. 2001::/23 and 2002::/16 can wrap IPv4 addresses, so they are out.
        boolean special = first == 0x20 && (second == 0x02 || (second == 0x01 && third < 2));
        return (first & 0xe0) == 0x20 && !special;
    }
}

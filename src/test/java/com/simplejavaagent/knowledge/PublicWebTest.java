package com.simplejavaagent.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PublicWebTest {

    @ParameterizedTest
    @ValueSource(strings = {"8.8.8.8", "100.128.0.1", "172.32.0.1", "2606:4700::1111"})
    void allowsPublicAddresses(String address) throws Exception {
        assertThat(PublicWeb.isPublic(InetAddress.getByName(address))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.0.0.0", "127.0.0.1", "10.1.2.3", "172.17.0.1", "192.168.1.1", "169.254.169.254",
            "100.64.0.1", "198.18.0.1", "224.0.0.1", "255.255.255.255",
            "::", "::1", "fe80::1", "fc00::1", "fd12::1", "::ffff:10.0.0.1", "64:ff9b::a00:1", "2002:a00:1::"})
    void refusesAllOthers(String address) throws Exception {
        assertThat(PublicWeb.isPublic(InetAddress.getByName(address))).isFalse();
    }

    @Test
    void neverConnectsToThisComputer() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        try {
            for (String host : new String[] {"localhost", "127.0.0.1", "[::1]", "2130706433", "127.1"}) {
                String address = "http://" + host + ":" + server.getAddress().getPort() + "/";
                assertThatThrownBy(() -> new PublicWeb().get(address)).as(host)
                        .isInstanceOfAny(IOException.class, IllegalArgumentException.class);
            }
            assertThat(requests).hasValue(0);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void checksRedirectsToo() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
        int port = server.getAddress().getPort();
        AtomicInteger reached = new AtomicInteger();
        server.createContext("/start", exchange -> {
            exchange.getResponseHeaders().add("Location", exchange.getRequestURI().getQuery());
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/end", exchange -> {
            reached.incrementAndGet();
            exchange.sendResponseHeaders(200, 2);
            exchange.getResponseBody().write("ok".getBytes());
            exchange.close();
        });
        server.start();
        try {
            // 127.0.0.1 stands for a public site here, and 127.0.0.2 for a private one.
            PublicWeb web = new PublicWeb(address -> address.getHostAddress().equals("127.0.0.1"));
            String start = "http://127.0.0.1:" + port + "/start?http://";

            assertThat(web.get(start + "127.0.0.1:" + port + "/end").address()).hasPath("/end");
            assertThatThrownBy(() -> web.get(start + "127.0.0.2:" + port + "/end"))
                    .hasMessageContaining("not on the public internet");
            assertThat(reached).hasValue(1);
        } finally {
            server.stop(0);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"file:///etc/passwd", "ftp://example.com/", "example.com", "http://user:pw@example.com/", "http://a b"})
    void refusesOtherKindsOfAddress(String address) {
        assertThatThrownBy(() -> PublicWeb.parse(address)).isInstanceOf(IllegalArgumentException.class);
    }
}

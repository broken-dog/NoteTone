package io.github.broken_dog.notetone.config;

import io.github.broken_dog.notetone.config.ResourcePackSettings.HttpMode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResourcePackSettingsTest {

    private static final String PUBLIC = "https://cdn.example.com/public.zip?v=2";

    private static ResourcePackSettings settings(HttpMode mode, String url, String advertisedHost) {
        return new ResourcePackSettings(false, "", url, "127.0.0.1", 8123, "/local.zip", advertisedHost, mode);
    }

    @Test
    void explicitUrlWinsRegardlessOfWhetherHttpIsRequired() {
        for (HttpMode mode : HttpMode.values()) {
            ResourcePackSettings settings = settings(mode, PUBLIC, "packs.example.com");
            assertEquals(mode == HttpMode.ENABLED, settings.shouldStartHttp("127.0.0.1"));
            assertEquals(PUBLIC, settings.resolvePackUrl("127.0.0.1", 0));
            assertEquals(PUBLIC, settings.resolvePackUrl("", 8123));
        }
    }

    @Test
    void automaticUrlUsesAdvertisedHostThenServerIpAndActualPort() {
        ResourcePackSettings auto = settings(HttpMode.AUTO, "", " ");
        assertTrue(auto.shouldStartHttp("192.0.2.10"));
        assertEquals("http://192.0.2.10:9000/local.zip", auto.resolvePackUrl(" 192.0.2.10 ", 9000));
        assertNull(auto.resolvePackUrl("192.0.2.10", 0));

        ResourcePackSettings named = settings(HttpMode.AUTO, "", "packs.example.com");
        assertTrue(named.shouldStartHttp(null));
        assertEquals("http://packs.example.com:8123/local.zip", named.resolvePackUrl("192.0.2.10", 8123));
        ResourcePackSettings disabled = settings(HttpMode.DISABLED, "", "packs.example.com");
        assertFalse(disabled.shouldStartHttp("192.0.2.10"));
        assertNull(disabled.resolvePackUrl("192.0.2.10", 8123));
    }

    @Test
    void missingOrWildcardHostPreventsAutoButNotExplicitListening() {
        ResourcePackSettings auto = settings(HttpMode.AUTO, "", "");
        ResourcePackSettings enabled = settings(HttpMode.ENABLED, "", "");
        assertFalse(auto.shouldStartHttp(null));
        for (String ip : List.of("", " ", "0.0.0.0", "::", "[::]", "0:0:0:0:0:0:0:0")) {
            assertFalse(auto.shouldStartHttp(ip));
            assertNull(auto.resolvePackUrl(ip, 8123));
            assertTrue(enabled.shouldStartHttp(ip));
            assertNull(enabled.resolvePackUrl(ip, 8123));
        }
    }

    @Test
    void ipv6HasExactlyOnePairOfBrackets() {
        for (String host : List.of("2001:db8::1", "[2001:db8::1]")) {
            assertEquals("http://[2001:db8::1]:8123/local.zip",
                    settings(HttpMode.ENABLED, "", host).resolvePackUrl(null, 8123));
        }
    }

    @Test
    void bindingOnlyIncludesListenerAddressPortAndPath() {
        ResourcePackSettings initial = settings(HttpMode.AUTO, "", "localhost");
        assertTrue(initial.sameHttpBinding(new ResourcePackSettings(true, "prompt", PUBLIC,
                "127.0.0.1", 8123, "/local.zip", "", HttpMode.ENABLED)));
        assertFalse(initial.sameHttpBinding(new ResourcePackSettings(false, "", "",
                "0.0.0.0", 8123, "/local.zip", "localhost")));
        assertFalse(initial.sameHttpBinding(new ResourcePackSettings(false, "", "",
                "127.0.0.1", 8124, "/local.zip", "localhost")));
        assertFalse(initial.sameHttpBinding(new ResourcePackSettings(false, "", "",
                "127.0.0.1", 8123, "/other.zip", "localhost")));
    }
}

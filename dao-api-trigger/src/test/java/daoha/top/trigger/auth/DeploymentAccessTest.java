package daoha.top.trigger.auth;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DeploymentAccessTest {
    private static final String BASE = "http://dao-api:8091/v1";
    private final DeploymentAccess access = new DeploymentAccess(true,
            "172.30.89.10, 172.30.89.11", "172.30.90.3", BASE);

    @Test
    void clientAddressesAreExactAndLimitedToDataRoutes() {
        for (String client : List.of("172.30.89.10", "172.30.89.11")) {
            assertTrue(access.permits(client, "/v1/chat/completions"));
            assertTrue(access.permits(client, "/v1/models"));
            for (String path : List.of("/health", "/login.html", "/api/v1/login", "/api/v1/security/settings")) {
                assertFalse(access.permits(client, path));
            }
        }
        assertFalse(access.permits("172.30.89.12", "/v1/models"));
        assertFalse(access.permits("172.30.89.1", "/api/v1/login"));
        assertFalse(access.permits("127.0.0.1", "/v1/models"));
        assertTrue(access.permits("127.0.0.1", "/health"));
    }

    @Test
    void managementPeerHasNoDataOrGuestRoutes() {
        assertTrue(access.permits("172.30.90.3", "/api/v1/login"));
        for (String path : List.of("/api/v1/auth/guest", "/api/v1/guest/models", "/guest.html", "/v1/models")) {
            assertFalse(access.permits("172.30.90.3", path));
        }
    }

    @Test
    void incompleteOrAmbiguousConfigCannotStart() {
        for (String invalid : List.of("", "172.30.89.10,", "*", "127.0.0.1", "172.30.90.3",
                "172.30.89.0/24", "172.30.89.256", "10.0.1.01", "example.test")) {
            assertThrows(IllegalArgumentException.class, () -> new DeploymentAccess(true, invalid, "172.30.90.3", BASE));
        }
        assertThrows(IllegalArgumentException.class, () -> new DeploymentAccess(true, "10.0.1.2", "", BASE));
    }

    @Test
    void developmentIsLocalOnly() {
        var local = new DeploymentAccess(false, "", "", "");
        assertTrue(local.permits("127.0.0.1", "/v1/models"));
        assertTrue(local.permits("::1", "/api/v1/auth/guest"));
        assertFalse(local.permits("172.30.89.10", "/v1/chat/completions"));
    }
}

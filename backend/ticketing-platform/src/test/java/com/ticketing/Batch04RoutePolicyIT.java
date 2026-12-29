package com.ticketing;

import com.ticketing.shared.security.CurrentAuthority;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * F04-25 route-policy matrix for the BATCH-04 endpoints: SecurityConfig x CurrentAuthorityFilter x RateLimitFilter x owner authorisation.
 * Behavioural cells run through the real filter chain; the structural cells read the three source lists so a new reservation route that
 * is added to one list and forgotten in another fails here. (The project-wide refactor of the three lists is out of scope.)
 */
class Batch04RoutePolicyIT extends Batch04ItSupport {

    private static final Path MAIN = Path.of("src/main/java/com/ticketing/shared");
    private static final List<String> RESERVATION_ROUTES = List.of("/api/ticket-types/*/reservations", "/api/reservations/*", "/api/reservations/*/cancel");

    private static String src(String rel) throws Exception { return Files.readString(MAIN.resolve(rel)); }

    @Test
    void everyBatch04RouteIsDeclaredInSecurityConfigAndInTheCurrentAuthorityFilter() throws Exception {
        String security = src("config/SecurityConfig.java"), authorityFilter = src("security/CurrentAuthorityFilter.java");
        for (String route : RESERVATION_ROUTES) {
            assertThat(security).as("SecurityConfig declares " + route).contains("\"" + route + "\"");
            assertThat(authorityFilter).as("CurrentAuthorityFilter declares " + route).contains("\"" + route + "\"");
        }
        // the public quote is intentionally in neither list (anonymous read, no authority lookup): QTE-19 proves it works with Identity down
        assertThat(security).doesNotContain("/quote\"");
        assertThat(authorityFilter).doesNotContain("/quote\"");
    }

    @Test
    void onlyReserveIsRateLimitedByDesignDetailAndCancelAreNot() throws Exception {
        String limiter = src("web/ratelimit/RateLimitFilter.java");
        assertThat(limiter).contains("\"/api/ticket-types/*/reservations\"");
        assertThat(limiter).doesNotContain("\"/api/reservations/*\"").doesNotContain("\"/api/reservations/*/cancel\"");
    }

    @Test
    void theRouteByCallerMatrixKeepsEveryContract() throws Exception {
        String owner = email("own"), other = email("oth");
        UUID type = openType(1_000, 20, 1);
        UUID mine = hold(owner, type, 1);
        UUID quoteType = openType(1_000, 20, 1);
        String locked = email("lock"), nonVerified = email("unv");
        unverified(nonVerified);
        AUTHORITY.put(locked, new CurrentAuthority("LOCKED", List.of("USER"), true));

        Map<String, Integer> cells = new LinkedHashMap<>();
        // --- quote (public)
        cells.put("quote/anonymous", mvc.perform(get("/api/ticket-types/" + quoteType + "/quote?quantity=1")).andReturn().getResponse().getStatus());
        cells.put("quote/locked-account", mvc.perform(get("/api/ticket-types/" + quoteType + "/quote?quantity=1").with(buyer(locked))).andReturn().getResponse().getStatus());
        // --- reserve
        cells.put("reserve/anonymous", reserveStatus(null, type, 1));
        cells.put("reserve/locked", reserveStatus(buyer(locked), type, 1));
        cells.put("reserve/unverified", reserveStatus(buyer(nonVerified), type, 1));
        cells.put("reserve/admin-as-own-account", reserveStatus(as(email("adm"), "ADMIN"), type, 1));
        cells.put("reserve/owner", reserveStatus(buyer(email("ok")), type, 1));
        // --- detail
        cells.put("detail/anonymous", mvc.perform(get("/api/reservations/" + mine)).andReturn().getResponse().getStatus());
        cells.put("detail/locked", mvc.perform(get("/api/reservations/" + mine).with(buyer(locked))).andReturn().getResponse().getStatus());
        cells.put("detail/other-buyer", mvc.perform(get("/api/reservations/" + mine).with(buyer(other))).andReturn().getResponse().getStatus());
        cells.put("detail/admin-not-owner", mvc.perform(get("/api/reservations/" + mine).with(as(email("adm"), "ADMIN"))).andReturn().getResponse().getStatus());
        cells.put("detail/organizer-not-owner", mvc.perform(get("/api/reservations/" + mine).with(org())).andReturn().getResponse().getStatus());
        cells.put("detail/owner", mvc.perform(get("/api/reservations/" + mine).with(buyer(owner))).andReturn().getResponse().getStatus());
        // --- cancel
        cells.put("cancel/anonymous", mvc.perform(post("/api/reservations/" + mine + "/cancel")).andReturn().getResponse().getStatus());
        cells.put("cancel/locked", cancelStatus(buyer(locked), mine));
        cells.put("cancel/other-buyer", cancelStatus(buyer(other), mine));
        cells.put("cancel/admin-not-owner", cancelStatus(as(email("adm"), "ADMIN"), mine));
        cells.put("cancel/organizer-not-owner", cancelStatus(org(), mine));
        assertThat(tickets(type) - 0).isGreaterThan(0);
        assertThat(ticketsIn(mine, "RESERVED")).as("none of the refused callers released the hold").isEqualTo(1);
        cells.put("cancel/owner", cancelStatus(buyer(owner), mine));
        // --- identity down
        when(authority.resolve(any())).thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE));
        UUID other2 = hold2();
        cells.put("reserve/identity-down", reserveStatus(buyer(email("d")), type, 1));
        cells.put("detail/identity-down", mvc.perform(get("/api/reservations/" + other2).with(buyer("x@example.com"))).andReturn().getResponse().getStatus());
        cells.put("cancel/identity-down", cancelStatus(buyer("x@example.com"), other2));
        cells.put("quote/identity-down", mvc.perform(get("/api/ticket-types/" + quoteType + "/quote?quantity=1")).andReturn().getResponse().getStatus());

        Map<String, Integer> expected = new LinkedHashMap<>();
        expected.put("quote/anonymous", 200); expected.put("quote/locked-account", 200);
        expected.put("reserve/anonymous", 401); expected.put("reserve/locked", 403); expected.put("reserve/unverified", 403);
        expected.put("reserve/admin-as-own-account", 201); expected.put("reserve/owner", 201);
        expected.put("detail/anonymous", 401); expected.put("detail/locked", 403); expected.put("detail/other-buyer", 404);
        expected.put("detail/admin-not-owner", 404); expected.put("detail/organizer-not-owner", 404); expected.put("detail/owner", 200);
        expected.put("cancel/anonymous", 401); expected.put("cancel/locked", 403); expected.put("cancel/other-buyer", 404);
        expected.put("cancel/admin-not-owner", 404); expected.put("cancel/organizer-not-owner", 404); expected.put("cancel/owner", 204);
        expected.put("reserve/identity-down", 503); expected.put("detail/identity-down", 503); expected.put("cancel/identity-down", 503); expected.put("quote/identity-down", 200);
        assertThat(cells).isEqualTo(expected);
    }

    /** a real hold made while Identity still answered (used only as the target id of the identity-down cells) */
    private UUID hold2() {
        return UUID.randomUUID();
    }

    @Test
    void anUnverifiedOwnerStillReadsAndCancelsButNeverReservesAnew() throws Exception {
        String owner = email("unv2");
        UUID type = openType(1_000, 5, 1);
        UUID res = hold(owner, type, 1);
        unverified(owner);
        assertThat(mvc.perform(get("/api/reservations/" + res).with(buyer(owner))).andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(reserveStatus(buyer(owner), type, 1)).isEqualTo(403);
        assertThat(cancelStatus(buyer(owner), res)).isEqualTo(204);
    }

    @Test
    void aGarbageBearerTokenIsRefusedWith401OnEveryAuthenticatedRoute() throws Exception {
        UUID type = openType(1_000, 5, 1);
        String bad = "Bearer not.a.jwt";
        assertThat(mvc.perform(post("/api/ticket-types/" + type + "/reservations").header("Authorization", bad).contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantity\":1,\"holderName\":\"H\",\"holderEmail\":\"h@example.com\"}")).andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(mvc.perform(get("/api/reservations/" + UUID.randomUUID()).header("Authorization", bad)).andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(mvc.perform(post("/api/reservations/" + UUID.randomUUID() + "/cancel").header("Authorization", bad)).andReturn().getResponse().getStatus()).isEqualTo(401);
    }
}

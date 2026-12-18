package com.cinebook.reporting;

import com.cinebook.repository.AccountRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "CINEBOOK_REPORTING_TESTS", matches = "true")
class SqlServerReportingTests {
    @LocalServerPort int port;
    @Autowired ObjectMapper mapper;
    @MockitoSpyBean AccountRepository accounts;
    private static final List<String> REPORTS = List.of("daily", "movies");
    private static final String BOTH = "?from=2026-12-01&to=2026-12-02";

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
    }

    private HttpResponse<String> get(HttpClient client, String path) throws Exception {
        return client.send(request(path).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpClient login(String username, String password) throws Exception {
        var client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        var csrf = mapper.readTree(get(client, "/api/auth/csrf").body());
        var body = mapper.writeValueAsString(Map.of("username", username, "password", password));
        var login = request("/api/auth/login").header("Content-Type", "application/json")
                .header(csrf.get("headerName").asString(), csrf.get("token").asString())
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        assertThat(client.send(login, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
        return client;
    }

    private JsonNode report(HttpClient client, String kind, String query, int status) throws Exception {
        var response = get(client, "/api/reports/revenue/" + kind + query);
        assertThat(response.statusCode()).as("%s %s", kind, response.body()).isEqualTo(status);
        return mapper.readTree(response.body());
    }

    @Test
    void bothReportsMatchCompleteFixture() throws Exception {
        var admin = login("admin", "AdminDemo123!");
        var daily = report(admin, "daily", BOTH, 200);
        var movies = report(admin, "movies", BOTH, 200);
        for (var result : List.of(daily, movies)) {
            assertThat(result.size()).isEqualTo(6);
            assertThat(result.get("from").asString()).isEqualTo("2026-12-01");
            assertThat(result.get("to").asString()).isEqualTo("2026-12-02");
            assertThat(result.get("grossRevenue").asInt()).isEqualTo(420000);
            assertThat(result.get("refundAmount").asInt()).isEqualTo(235000);
            assertThat(result.get("netRevenue").asInt()).isEqualTo(185000);
        }
        assertThat(daily.get("items")).isEqualTo(mapper.readTree("""
                [{"date":"2026-12-01","netRevenue":370000},{"date":"2026-12-02","netRevenue":-185000}]
                """));
        assertThat(movies.get("items")).isEqualTo(mapper.readTree("""
                [{"movieId":2,"title":"Inception","netRevenue":185000,"rank":1},
                 {"movieId":1,"title":"Interstellar","netRevenue":0,"rank":2},
                 {"movieId":3,"title":"Dune: Part Two","netRevenue":0,"rank":2}]
                """));
    }

    @Test
    void midnightSeparatesRefundsAndTiedFilmsKeepTheirRank() throws Exception {
        var admin = login("admin", "AdminDemo123!");
        var first = "?from=2026-12-01&to=2026-12-01";
        var next = "?from=2026-12-02&to=2026-12-02";
        for (var kind : REPORTS) {
            var day1 = report(admin, kind, first, 200);
            var day2 = report(admin, kind, next, 200);
            assertThat(day1.get("refundAmount").asInt()).isEqualTo(50000);
            assertThat(day2.get("refundAmount").asInt()).isEqualTo(185000);
            assertThat(day2.get("netRevenue").asInt()).isEqualTo(-185000);
        }
        assertThat(report(admin, "movies", first, 200).get("items")).isEqualTo(mapper.readTree("""
                [{"movieId":1,"title":"Interstellar","netRevenue":185000,"rank":1},
                 {"movieId":2,"title":"Inception","netRevenue":185000,"rank":1},
                 {"movieId":3,"title":"Dune: Part Two","netRevenue":0,"rank":2}]
                """));
    }

    @Test
    void emptyRangeAndInvalidParameters() throws Exception {
        var admin = login("admin", "AdminDemo123!");
        for (var kind : REPORTS) {
            assertThat(report(admin, kind, "?from=2026-12-03&to=2026-12-03", 200))
                    .isEqualTo(mapper.readTree("""
                    {"from":"2026-12-03","to":"2026-12-03","grossRevenue":0,"refundAmount":0,"netRevenue":0,"items":[]}
                    """));
            for (var query : List.of("", "?from=2026-12-01", "?to=2026-12-02",
                    "?from=2026-12-03&to=2026-12-02", "?from=2026-02-30&to=2026-12-02",
                    "?from=2026-1-01&to=2026-12-02")) {
                assertThat(report(admin, kind, query, 400).get("code").asString()).isEqualTo("VALIDATION_ERROR");
            }
        }
    }

    @Test
    void onlyAdminCanReadRevenue() throws Exception {
        var guest = HttpClient.newHttpClient();
        var customer = login("customer01", "CustomerDemo123!");
        var staff = login("staff01", "StaffDemo123!");
        for (var kind : REPORTS) {
            assertThat(report(guest, kind, BOTH, 401).get("code").asString()).isEqualTo("AUTHENTICATION_REQUIRED");
            for (var member : List.of(customer, staff)) {
                assertThat(report(member, kind, BOTH + "&role=ADMIN", 403).get("code").asString())
                        .isEqualTo("ACCESS_DENIED");
            }
        }
    }

    @Test
    void inactiveAccountLosesExistingAdminSession() throws Exception {
        var admin = login("admin", "AdminDemo123!");
        var id = accounts.loadUserByUsername("admin").userId();
        doReturn(false).when(accounts).isActive(id);
        for (var kind : REPORTS) {
            assertThat(report(admin, kind, BOTH, 401).get("code").asString()).isEqualTo("AUTHENTICATION_REQUIRED");
        }
    }
}

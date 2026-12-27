package org.sjtu.se.bookstore.governance;

import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Real Sentinel FlowRuleManager/SphU; only the servlet request objects are mocks. */
class BookDetailRateLimitFilterTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private BookDetailRateLimitFilter filter;

    @BeforeEach
    void loadRuleAndWaitForEmptyWindow() throws Exception {
        filter = new BookDetailGovernance().bookDetailRateLimit(mapper, 5).getFilter();
        // Sentinel's QPS statistic is a 1-second sliding window; start each test from an empty window.
        Thread.sleep(1100);
    }

    private MockHttpServletResponse send(String method, String path) throws Exception {
        var request = new MockHttpServletRequest(method, path);
        request.setServletPath(path);
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }

    @Test
    void loadsQpsRuleOfFiveForBookDetail() {
        List<FlowRule> rules = FlowRuleManager.getRules();
        assertEquals(1, rules.size());
        FlowRule rule = rules.get(0);
        assertEquals("book-detail", rule.getResource());
        assertEquals(RuleConstant.FLOW_GRADE_QPS, rule.getGrade());
        assertEquals(5.0, rule.getCount());
        assertEquals(RuleConstant.CONTROL_BEHAVIOR_DEFAULT, rule.getControlBehavior());
    }

    @Test
    void burstOfTwentyAcrossAliasesLetsFiveThroughAndRejectsTheRestWith429() throws Exception {
        String[] aliases = {"/api/v1/books/1", "/api/books/2", "/api/v1/book/3", "/api/book/4"};
        List<MockHttpServletResponse> responses = new ArrayList<>();
        for (int i = 0; i < 20; i++) responses.add(send("GET", aliases[i % aliases.length]));

        long passed = responses.stream().filter(r -> r.getStatus() == 200).count();
        long limited = responses.stream().filter(r -> r.getStatus() == 429).count();
        assertEquals(5, passed);
        assertEquals(15, limited);

        MockHttpServletResponse rejected = responses.stream().filter(r -> r.getStatus() == 429).findFirst().orElseThrow();
        assertEquals("1", rejected.getHeader("Retry-After"));
        assertEquals("5", rejected.getHeader("X-RateLimit-Limit"));
        JsonNode body = mapper.readTree(rejected.getContentAsString());
        assertEquals("RATE_LIMITED", body.get("code").asText());
        assertEquals("book-detail", body.get("resource").asText());
    }

    @Test
    void simultaneousBurstStillAdmitsAtMostFive() throws Exception {
        for (int round = 0; round < 5; round++) {
            Thread.sleep(1100);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
            try (var pool = Executors.newFixedThreadPool(20)) {
                for (int i = 0; i < 20; i++) {
                    futures.add(pool.submit(() -> { start.await(); return send("GET", "/api/v1/books/1"); }));
                }
                start.countDown();
                int passed = 0;
                for (var future : futures) if (future.get(5, TimeUnit.SECONDS).getStatus() == 200) passed++;
                assertEquals(5, passed, "round " + round);
            }
        }
    }

    @Test
    void quotaRecoversAfterTheOneSecondWindow() throws Exception {
        for (int i = 0; i < 10; i++) send("GET", "/api/v1/books/1");
        assertEquals(429, send("GET", "/api/v1/books/1").getStatus());
        Thread.sleep(1100);
        assertEquals(200, send("GET", "/api/v1/books/1").getStatus());
    }

    @Test
    void otherEndpointsAreNotLimitedEvenWhenDetailQuotaIsExhausted() throws Exception {
        for (int i = 0; i < 10; i++) send("GET", "/api/v1/books/1");
        assertEquals(429, send("GET", "/api/v1/books/1").getStatus());

        for (String path : List.of("/api/v1/books", "/api/v1/admin/books/1", "/api/orders/abc")) {
            for (int i = 0; i < 10; i++) {
                assertEquals(200, send("GET", path).getStatus(), path);
            }
        }
        MockHttpServletResponse update = send("PUT", "/api/v1/admin/books/1");
        assertEquals(200, update.getStatus());
        assertTrue(update.getHeader("X-RateLimit-Limit") == null);
    }
}

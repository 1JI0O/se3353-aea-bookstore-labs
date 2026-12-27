package org.sjtu.se.bookstore.governance;

import com.alibaba.csp.sentinel.Entry;
import com.alibaba.csp.sentinel.EntryType;
import com.alibaba.csp.sentinel.SphU;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;

/**
 * 用 Sentinel 资源 {@value BookDetailGovernance#RESOURCE} 保护 GET /api[/v1]/book[s]/{id}。
 * 所有别名路径、所有图书 ID 共享同一配额；列表、下单、管理接口不受影响。
 */
public class BookDetailRateLimitFilter extends OncePerRequestFilter {
    private static final Pattern DETAIL_PATH = Pattern.compile("^/api(?:/v1)?/books?/[^/]+$");
    private final ObjectMapper mapper;
    private final int qps;
    private final ReentrantLock admission = new ReentrantLock();

    public BookDetailRateLimitFilter(ObjectMapper mapper, int qps) {
        this.mapper = mapper;
        this.qps = qps;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"GET".equals(request.getMethod()) || !DETAIL_PATH.matcher(request.getServletPath()).matches();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setHeader("X-RateLimit-Limit", Integer.toString(qps));
        Entry entry = null;
        // Sentinel 先在 FlowSlot 检查通过数、再在 StatisticSlot 累加，两步之间不是原子的：
        // 同一毫秒到达的并发请求会同时通过检查（实测 20 并发一次放行 6-10 个）。
        // 两步都在 SphU.entry 内完成，串行化这一调用即可严格保证每秒最多 qps 个；临界区只有微秒级。
        admission.lock();
        try {
            entry = SphU.entry(BookDetailGovernance.RESOURCE, EntryType.IN);
        } catch (BlockException blocked) {
            // 被 Sentinel 拒绝，entry 保持 null
        } finally {
            admission.unlock();
        }
        if (entry == null) {
            // 超过 QPS 阈值：HTTP 429 Too Many Requests
            response.setStatus(429);
            response.setContentType("application/json");
            response.setCharacterEncoding("UTF-8");
            response.setHeader("Retry-After", "1");
            mapper.writeValue(response.getWriter(), Map.of("success", false, "code", "RATE_LIMITED",
                    "message", "图书详情访问过于频繁，请在 1 秒后重试", "resource", BookDetailGovernance.RESOURCE,
                    "limit", qps));
            return;
        }
        try {
            chain.doFilter(request, response);
        } finally {
            entry.exit();
        }
    }
}

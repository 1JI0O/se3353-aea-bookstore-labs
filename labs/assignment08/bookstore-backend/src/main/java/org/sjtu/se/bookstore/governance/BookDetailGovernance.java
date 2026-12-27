package org.sjtu.se.bookstore.governance;

import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

import java.util.List;

/** Sentinel 流控规则：图书详情接口每秒最多 5 个请求，超出快速失败。 */
@Configuration
public class BookDetailGovernance {
    public static final String RESOURCE = "book-detail";

    static FlowRule bookDetailRule(int qps) {
        FlowRule rule = new FlowRule(RESOURCE);
        rule.setGrade(RuleConstant.FLOW_GRADE_QPS);                    // 按 QPS 限流
        rule.setCount(qps);                                            // 阈值，默认 5
        rule.setLimitApp(RuleConstant.LIMIT_APP_DEFAULT);              // 不区分调用来源
        rule.setControlBehavior(RuleConstant.CONTROL_BEHAVIOR_DEFAULT); // 超出直接拒绝
        return rule;
    }

    @Bean
    public FilterRegistrationBean<BookDetailRateLimitFilter> bookDetailRateLimit(
            ObjectMapper mapper, @Value("${bookstore.governance.book-detail-qps:5}") int qps) {
        if (qps < 1) {
            throw new IllegalArgumentException("book-detail-qps must be positive");
        }
        FlowRuleManager.loadRules(List.of(bookDetailRule(qps)));
        var registration = new FilterRegistrationBean<>(new BookDetailRateLimitFilter(mapper, qps));
        registration.addUrlPatterns("/api/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 20); // JWT 过滤器为 +10，先认证再限流
        return registration;
    }
}

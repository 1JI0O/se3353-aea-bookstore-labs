package org.sjtu.se.inventory;

import jakarta.servlet.ServletException;
import org.apache.seata.core.context.RootContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import static org.assertj.core.api.Assertions.*;

class InternalRpcFilterTest {
    private final InternalRpcFilter filter = new InternalRpcFilter("test-internal-token");
    @AfterEach void clear() { RootContext.unbind(); }
    @Test void rejectsUnauthenticatedCallerBeforeBindingXid() throws Exception {
        var request = new MockHttpServletRequest();
        request.addHeader(RootContext.KEY_XID, "untrusted-xid");
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> fail("Must not dispatch"));
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(RootContext.getXID()).isNull();
    }
    @Test void bindsContextForRequestAndRemovesItAfterSuccess() throws Exception {
        var request = new MockHttpServletRequest();
        request.addHeader("X-Internal-Token", "test-internal-token");
        request.addHeader(RootContext.KEY_XID, "127.0.0.1:8091:123");
        filter.doFilter(request, new MockHttpServletResponse(), (req, res) ->
                assertThat(RootContext.getXID()).isEqualTo("127.0.0.1:8091:123"));
        assertThat(RootContext.getXID()).isNull();
    }
    @Test void removesContextEvenWhenDownstreamThrows() {
        var request = new MockHttpServletRequest();
        request.addHeader("X-Internal-Token", "test-internal-token");
        request.addHeader(RootContext.KEY_XID, "127.0.0.1:8091:456");
        assertThatThrownBy(() -> filter.doFilter(request, new MockHttpServletResponse(),
                (req, res) -> { throw new ServletException("injected"); })).isInstanceOf(ServletException.class);
        assertThat(RootContext.getXID()).isNull();
    }
}

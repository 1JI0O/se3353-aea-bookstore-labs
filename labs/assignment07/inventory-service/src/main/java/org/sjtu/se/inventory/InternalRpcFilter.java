package org.sjtu.se.inventory;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.seata.core.context.RootContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Authenticate RPC before binding the transaction context; always clean the thread. */
@Component
public class InternalRpcFilter extends OncePerRequestFilter {
    private final byte[] token;
    public InternalRpcFilter(@Value("${bookstore.internal-token}") String token) {
        if (token.isBlank()) throw new IllegalArgumentException("INTERNAL_TOKEN must not be blank");
        this.token = token.getBytes(StandardCharsets.UTF_8);
    }
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                              FilterChain chain) throws IOException, ServletException {
        String provided = request.getHeader("X-Internal-Token");
        if (provided == null || !MessageDigest.isEqual(token, provided.getBytes(StandardCharsets.UTF_8))) {
            response.sendError(403); return;
        }
        String xid = request.getHeader(RootContext.KEY_XID);
        try {
            if (xid != null && !xid.isBlank()) RootContext.bind(xid);
            chain.doFilter(request, response);
        } finally { RootContext.unbind(); }
    }
}

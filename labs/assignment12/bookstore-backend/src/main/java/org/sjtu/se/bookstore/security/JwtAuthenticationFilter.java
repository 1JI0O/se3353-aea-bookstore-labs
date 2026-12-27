package org.sjtu.se.bookstore.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.sjtu.se.bookstore.dto.ApiResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.security.Principal;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Stateless authentication and authorization for all /api/* endpoints. */
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private static final Set<String> PUBLIC_POSTS = Set.of(
            "/api/v1/users/login", "/api/v1/users/register");
    private static final Set<String> PUBLIC_GETS = Set.of(
            "/api/health", "/api/v1/health");
    private static final Pattern USER_RESOURCE = Pattern.compile("^/api/v1/users/(\\d+)/(cart|orders|stats)(/.*)?$");
    private static final Pattern USER_MANAGEMENT = Pattern.compile("^/api/v1/users/\\d+/(enable|disable)$");
    private final JwtService jwtService;
    private final ObjectMapper mapper;

    public JwtAuthenticationFilter(JwtService jwtService, ObjectMapper mapper) {
        this.jwtService = jwtService;
        this.mapper = mapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        Thread thread = Thread.currentThread();
        response.setHeader("X-Thread-Virtual", Boolean.toString(thread.isVirtual()));
        response.setHeader("X-Thread-Name", thread.getName());
        String path = request.getServletPath();
        if ("OPTIONS".equals(request.getMethod())
                || ("POST".equals(request.getMethod()) && PUBLIC_POSTS.contains(path))
                || ("GET".equals(request.getMethod()) && PUBLIC_GETS.contains(path))) {
            chain.doFilter(request, response);
            return;
        }
        String header = request.getHeader("Authorization");
        if (header == null || !header.regionMatches(true, 0, "Bearer ", 0, 7)
                || header.substring(7).isBlank()) {
            reject(response, 401, "请携带 Authorization: Bearer <token>");
            return;
        }
        JwtPrincipal identity;
        try {
            identity = jwtService.verify(header.substring(7).trim());
        } catch (JwtException | IllegalArgumentException exception) {
            reject(response, 401, "Token 无效或已过期，请重新登录");
            return;
        }
        boolean adminEndpoint = path.startsWith("/api/v1/admin/") || path.startsWith("/api/admin/")
                || path.equals("/api/v1/users") || USER_MANAGEMENT.matcher(path).matches();
        if (adminEndpoint && !"ADMIN".equals(identity.role())) {
            reject(response, 403, "此接口仅允许管理员访问");
            return;
        }
        Matcher resource = USER_RESOURCE.matcher(path);
        if (resource.matches() && !resource.group(1).equals(Long.toString(identity.userId()))) {
            reject(response, 403, "不能访问其他用户的资源");
            return;
        }
        chain.doFilter(new HttpServletRequestWrapper(request) {
            @Override public Principal getUserPrincipal() { return identity; }
            @Override public String getRemoteUser() { return identity.username(); }
            @Override public boolean isUserInRole(String role) { return identity.role().equals(role); }
        }, response);
    }

    private void reject(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        if (status == 401) { response.setHeader("WWW-Authenticate", "Bearer"); }
        mapper.writeValue(response.getWriter(), ApiResponse.fail(message));
    }
}

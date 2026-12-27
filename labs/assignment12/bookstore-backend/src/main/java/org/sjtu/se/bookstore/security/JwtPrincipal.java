package org.sjtu.se.bookstore.security;

import java.security.Principal;

/** Identity exists only on the current request, never in an HttpSession. */
public record JwtPrincipal(long userId, String username, String role) implements Principal {
    @Override
    public String getName() { return username; }
}

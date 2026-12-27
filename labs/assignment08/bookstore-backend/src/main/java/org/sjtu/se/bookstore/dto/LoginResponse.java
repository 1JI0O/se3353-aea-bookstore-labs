package org.sjtu.se.bookstore.dto;

public record LoginResponse(UserResponse user, String accessToken, String tokenType, long expiresIn) {
}

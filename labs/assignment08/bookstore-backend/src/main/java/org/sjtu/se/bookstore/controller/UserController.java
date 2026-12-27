package org.sjtu.se.bookstore.controller;

import org.sjtu.se.bookstore.dto.ApiResponse;
import org.sjtu.se.bookstore.dto.LoginRequest;
import org.sjtu.se.bookstore.dto.LoginResponse;
import org.sjtu.se.bookstore.security.JwtService;
import org.sjtu.se.bookstore.dto.RegisterRequest;
import org.sjtu.se.bookstore.dto.UserResponse;
import org.sjtu.se.bookstore.entity.User;
import org.sjtu.se.bookstore.service.UserService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users")
public class UserController {

    private final UserService userService;
    private final JwtService jwtService;

    public UserController(UserService userService, JwtService jwtService) {
        this.userService = userService;
        this.jwtService = jwtService;
    }

    @PostMapping("/register")
    public ApiResponse<UserResponse> register(@RequestBody RegisterRequest request) {
        User user = userService.register(request);
        return ApiResponse.ok("注册成功", UserResponse.from(user));
    }

    @PostMapping("/login")
    public ResponseEntity<ApiResponse<LoginResponse>> login(@RequestBody LoginRequest request) {
        try {
            User user = userService.login(request);
            return ResponseEntity.ok().header("Cache-Control", "no-store")
                    .body(ApiResponse.ok("登录成功", new LoginResponse(UserResponse.from(user),
                            jwtService.issue(user), "Bearer", jwtService.ttlSeconds())));
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).header("WWW-Authenticate", "Bearer")
                    .body(ApiResponse.fail(exception.getMessage()));
        }
    }

    @GetMapping
    public java.util.List<UserResponse> getUsers() {
        return userService.getAllUsers().stream()
                .map(UserResponse::from)
                .toList();
    }

    /** Owner-only: JwtAuthenticationFilter rejects /users/{id}/profile for any other user id. */
    @PutMapping("/{id}/profile")
    public ApiResponse<UserResponse> updateProfile(@PathVariable Long id, @RequestBody java.util.Map<String, String> body) {
        return ApiResponse.ok("资料已更新", UserResponse.from(userService.updateNickname(id, body.get("nickname"))));
    }

    @PostMapping("/{id}/disable")
    public ApiResponse<UserResponse> disableUser(@PathVariable Long id) {
        return ApiResponse.ok("用户已禁用", UserResponse.from(userService.setUserEnabled(id, false)));
    }

    @PostMapping("/{id}/enable")
    public ApiResponse<UserResponse> enableUser(@PathVariable Long id) {
        return ApiResponse.ok("用户已解禁", UserResponse.from(userService.setUserEnabled(id, true)));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse<Void>> handleIllegalArgument(IllegalArgumentException exception) {
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.fail(exception.getMessage()));
    }
}

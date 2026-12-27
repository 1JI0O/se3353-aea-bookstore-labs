package org.sjtu.se.bookstore.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class RuntimeController {
    @GetMapping("/api/v1/runtime")
    public Map<String, Object> runtime(HttpServletRequest request) {
        Thread thread = Thread.currentThread();
        return Map.of("javaVersion", Runtime.version().toString(),
                "virtual", thread.isVirtual(), "threadName", thread.getName(),
                "sessionCreated", request.getSession(false) != null,
                "authenticatedUser", request.getUserPrincipal().getName());
    }
}

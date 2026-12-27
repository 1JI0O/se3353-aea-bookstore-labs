package org.sjtu.se.bookstore.service;

import org.sjtu.se.bookstore.dto.LoginRequest;
import org.sjtu.se.bookstore.dto.RegisterRequest;
import org.sjtu.se.bookstore.entity.User;

import java.util.List;

public interface UserService {

    User register(RegisterRequest request);

    User login(LoginRequest request);

    User getUserById(Long id);

    List<User> getAllUsers();

    User setUserEnabled(Long id, boolean enabled);

    User updateNickname(Long id, String nickname);
}

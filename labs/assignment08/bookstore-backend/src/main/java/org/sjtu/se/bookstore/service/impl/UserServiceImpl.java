package org.sjtu.se.bookstore.service.impl;

import org.sjtu.se.bookstore.dto.LoginRequest;
import org.sjtu.se.bookstore.dto.RegisterRequest;
import org.sjtu.se.bookstore.entity.User;
import org.sjtu.se.bookstore.repository.UserRepository;
import org.sjtu.se.bookstore.service.UserService;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class UserServiceImpl implements UserService {

    static final int MAX_NICKNAME_LENGTH = 64;

    private final UserRepository userRepository;

    public UserServiceImpl(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public User register(RegisterRequest request) {
        if (!StringUtils.hasText(request.getUsername())) {
            throw new IllegalArgumentException("用户名不能为空");
        }
        if (!StringUtils.hasText(request.getPassword())) {
            throw new IllegalArgumentException("密码不能为空");
        }
        if (!request.getPassword().equals(request.getConfirmPassword())) {
            throw new IllegalArgumentException("两次输入的密码不一致");
        }
        if (!StringUtils.hasText(request.getEmail())) {
            throw new IllegalArgumentException("邮箱不能为空");
        }
        if (!request.getEmail().matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            throw new IllegalArgumentException("邮箱格式不正确");
        }
        userRepository.findByUsername(request.getUsername()).ifPresent(user -> {
            throw new IllegalArgumentException("用户名已存在");
        });

        User user = new User();
        user.setUsername(request.getUsername().trim());
        // 昵称可选，未填写时默认与用户名相同
        user.setNickname(normalizeNickname(StringUtils.hasText(request.getNickname())
                ? request.getNickname() : request.getUsername()));
        user.setPassword(request.getPassword());
        user.setRole("CUSTOMER");
        user.setEnabled(true);
        user.setEmail(request.getEmail());
        user.setPhone(request.getPhone());
        user.setAddress(request.getAddress());
        user.setCreatedAt(LocalDateTime.now());

        return userRepository.save(user);
    }

    @Override
    public User login(LoginRequest request) {
        if (!StringUtils.hasText(request.getUsername())) {
            throw new IllegalArgumentException("用户名不能为空");
        }
        if (!StringUtils.hasText(request.getPassword())) {
            throw new IllegalArgumentException("密码不能为空");
        }

        User user = userRepository.findByUsername(request.getUsername().trim())
                .orElseThrow(() -> new IllegalArgumentException("用户名或密码错误"));

        if (!request.getPassword().equals(user.getPassword())) {
            throw new IllegalArgumentException("用户名或密码错误");
        }
        if (!Boolean.TRUE.equals(user.getEnabled())) {
            throw new IllegalArgumentException("您的账号已经被禁用");
        }

        return user;
    }

    @Override
    public User getUserById(Long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("用户不存在"));
    }

    @Override
    public List<User> getAllUsers() {
        return userRepository.findAllByOrderById();
    }

    @Override
    public User setUserEnabled(Long id, boolean enabled) {
        User user = getUserById(id);
        user.setEnabled(enabled);
        return userRepository.save(user);
    }

    /** 只改 users.nickname；历史订单里的 orders.user_nickname 是下单时的快照，保持不变。 */
    @Override
    public User updateNickname(Long id, String nickname) {
        User user = getUserById(id);
        user.setNickname(normalizeNickname(nickname));
        return userRepository.save(user);
    }

    private static String normalizeNickname(String nickname) {
        if (!StringUtils.hasText(nickname)) {
            throw new IllegalArgumentException("昵称不能为空");
        }
        String trimmed = nickname.trim();
        if (trimmed.codePointCount(0, trimmed.length()) > MAX_NICKNAME_LENGTH) {
            throw new IllegalArgumentException("昵称不能超过 " + MAX_NICKNAME_LENGTH + " 个字符");
        }
        return trimmed;
    }
}

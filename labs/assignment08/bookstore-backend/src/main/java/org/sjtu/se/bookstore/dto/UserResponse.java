package org.sjtu.se.bookstore.dto;

import org.sjtu.se.bookstore.entity.User;

public class UserResponse {

    private Long id;
    private String username;
    private String nickname;
    private String role;
    private Boolean enabled;
    private String email;
    private String phone;
    private String address;

    public UserResponse() {
    }

    public UserResponse(Long id, String username, String nickname, String role, Boolean enabled,
                        String email, String phone, String address) {
        this.id = id;
        this.username = username;
        this.nickname = nickname;
        this.role = role;
        this.enabled = enabled;
        this.email = email;
        this.phone = phone;
        this.address = address;
    }

    public static UserResponse from(User user) {
        return new UserResponse(
                user.getId(),
                user.getUsername(),
                user.getNickname(),
                user.getRole(),
                user.getEnabled(),
                user.getEmail(),
                user.getPhone(),
                user.getAddress()
        );
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getNickname() {
        return nickname;
    }

    public void setNickname(String nickname) {
        this.nickname = nickname;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public Boolean getEnabled() {
        return enabled;
    }

    public void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = address;
    }
}

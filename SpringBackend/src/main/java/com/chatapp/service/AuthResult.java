package com.chatapp.service;

import com.chatapp.entity.User;

public record AuthResult(User user, String token) {
}

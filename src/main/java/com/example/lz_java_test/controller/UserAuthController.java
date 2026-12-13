package com.example.lz_java_test.controller;

import java.util.Map;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.lz_java_test.dto.AuthRequest;
import com.example.lz_java_test.service.UserAuthService;

/**
 * 用户登录 / 注册接口。
 * <p>
 * 支持两种登录方式：
 * <ul>
 * <li>邮箱登录：auth.sendCode 发送验证码 -> auth.verifyCode 验证并登录</li>
 * <li>密码登录：auth.register 注册设置密码 -> auth.passwordLogin 密码登录</li>
 * </ul>
 */
@RestController
@RequestMapping("/lz-api")
public class UserAuthController {

    private final UserAuthService userAuthService;

    public UserAuthController(UserAuthService userAuthService) {
        this.userAuthService = userAuthService;
    }

    /** 发送邮箱验证码。 */
    @PostMapping("/auth.sendCode")
    public Map<String, Object> sendCode(@RequestBody AuthRequest request) {
        return userAuthService.sendCode(request.getEmail(), request.getScene());
    }

    /** 验证验证码并登录（邮箱登录）。 */
    @PostMapping("/auth.verifyCode")
    public Map<String, Object> verifyCode(@RequestBody AuthRequest request) {
        return userAuthService.verifyCode(request.getEmail(), request.getCode());
    }

    /** 注册（需邮箱验证码）。 */
    @PostMapping("/auth.register")
    public Map<String, Object> register(@RequestBody AuthRequest request) {
        return userAuthService.register(request.getEmail(), request.getPassword(), request.getNickname(),
                request.getCode());
    }

    /** 密码登录。 */
    @PostMapping("/auth.passwordLogin")
    public Map<String, Object> passwordLogin(@RequestBody AuthRequest request) {
        return userAuthService.passwordLogin(request.getEmail(), request.getPassword());
    }
}
package com.example.lz_java_test.dto;

/**
 * 用户登录/注册相关接口的请求体。
 * <p>
 * 各接口只读取自己需要的字段，未用到的字段可为空：
 * <ul>
 * <li>发送验证码：email + scene（login 需已注册 / register 允许未注册）</li>
 * <li>验证验证码（邮箱登录）：email + code</li>
 * <li>注册：email + password（可选 nickname）</li>
 * <li>密码登录：email + password</li>
 * </ul>
 */
public class AuthRequest {

    private String email;

    private String code;

    private String password;

    private String nickname;

    private String scene;

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getNickname() {
        return nickname;
    }

    public void setNickname(String nickname) {
        this.nickname = nickname;
    }

    public String getScene() {
        return scene;
    }

    public void setScene(String scene) {
        this.scene = scene;
    }
}
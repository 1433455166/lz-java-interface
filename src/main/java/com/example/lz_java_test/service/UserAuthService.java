package com.example.lz_java_test.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * 用户登录 / 注册服务。
 * <p>
 * 负责：用户登录表（user_login）的创建、邮箱验证码登录、验证码注册与密码登录。
 * 验证码保存在内存中，2 分钟过期；同一邮箱半小时内最多发送 3 次验证码。
 */
@Service
public class UserAuthService {

    private static final Logger logger = LoggerFactory.getLogger(UserAuthService.class);

    /** 验证码有效期：2 分钟 */
    private static final long CODE_EXPIRE_MS = 120_000L;

    /** 新注册用户默认权限：2（普通用户） */
    private static final int DEFAULT_NEW_USER_PERMISSION = 2;

    /** 验证码发送频率限制：同一邮箱半小时内最多 3 次 */
    private static final long CODE_LIMIT_WINDOW_MS = 30 * 60_000L;
    private static final int CODE_LIMIT_MAX_SEND = 3;

    private final JdbcTemplate jdbcTemplate;
    private final JavaMailSender mailSender;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    /** 内存中的验证码：email -> (code, 过期时间) */
    private final Map<String, CodeEntry> verificationCodes = new ConcurrentHashMap<>();

    /** 验证码发送频率限制：email -> 近半小时内成功发送的时间戳列表 */
    private final Map<String, List<Long>> codeSendHistory = new ConcurrentHashMap<>();

    @Value("${spring.mail.username:}")
    private String mailFrom;

    public UserAuthService(JdbcTemplate jdbcTemplate, JavaMailSender mailSender) {
        this.jdbcTemplate = jdbcTemplate;
        this.mailSender = mailSender;
        ensureUserTable();
        ensurePermissionColumn();
        seedDefaultAccounts();
    }

    /** 确保用户登录表存在（不存在则创建）。 */
    private void ensureUserTable() {
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS user_login (
                    id BIGINT AUTO_INCREMENT PRIMARY KEY,
                    email VARCHAR(255) NOT NULL UNIQUE,
                    password VARCHAR(100) DEFAULT NULL,
                    nickname VARCHAR(100) DEFAULT NULL,
                    permission INT NOT NULL DEFAULT 1,
                    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """);
    }

    /**
     * 兼容旧表：为已存在的 user_login 表补充 permission 字段。
     * 权限等级：0 管理员（最高）、1 测试账号、2 普通注册用户（默认）。
     */
    private void ensurePermissionColumn() {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.COLUMNS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'user_login' AND COLUMN_NAME = 'permission'",
                Integer.class);
        if (count == null || count == 0) {
            jdbcTemplate.execute("ALTER TABLE user_login ADD COLUMN permission INT NOT NULL DEFAULT 1");
            logger.info("已为 user_login 表新增 permission 字段");
        }
    }

    /** 初始化内置账号（幂等：仅当邮箱不存在时插入）。 */
    private void seedDefaultAccounts() {
        String testPassword = passwordEncoder.encode("test1234");
        insertIfAbsent("test@test.com", testPassword, "test", 1);
        for (int i = 1; i <= 9; i++) {
            insertIfAbsent("test" + i + "@test.com", testPassword, "test" + i, 1);
        }
        insertIfAbsent("admin@admin.com", passwordEncoder.encode("admin123456CC!"), "admin", 0);
    }

    private void insertIfAbsent(String email, String hashedPassword, String nickname, int permission) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_login WHERE email = ?", Integer.class, email);
        if (count == null || count == 0) {
            jdbcTemplate.update(
                    "INSERT INTO user_login (email, password, nickname, permission) VALUES (?, ?, ?, ?)",
                    email, hashedPassword, nickname, permission);
            logger.info("已初始化内置账号：{}（权限 {}）", email, permission);
        }
    }

    /** 发送邮箱验证码。同一邮箱半小时内最多 3 次，超出提示系统繁忙。 */
    public Map<String, Object> sendCode(String email, String scene) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (!isValidEmail(email)) {
            return error(result, 400, "邮箱格式不正确");
        }
        // 登录场景需邮箱已注册，未注册直接引导去注册，避免发送验证码
        if (!"register".equals(scene) && findUserByEmail(email) == null) {
            return error(result, 404, "该邮箱尚未注册，请先注册");
        }
        if (isCodeSendLimitReached(email)) {
            return error(result, 429, "系统繁忙，请稍后再试");
        }

        String code = String.valueOf(ThreadLocalRandom.current().nextInt(1000, 10000));
        verificationCodes.put(email, new CodeEntry(code, System.currentTimeMillis() + CODE_EXPIRE_MS));

        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(mailFrom);
            message.setTo(email);
            message.setSubject("你的邮箱验证码");
            message.setText("您的验证码是 " + code + "，请妥善保管。此验证码将在 2 分钟后失效。");
            mailSender.send(message);
            recordCodeSend(email);
            logger.info("验证码已发送至邮箱：{}", email);
            return ok(result, "验证码已发送，请查收邮件");
        } catch (Exception e) {
            logger.error("验证码邮件发送失败，邮箱：{}，原因：{}", email, e.getMessage(), e);
            verificationCodes.remove(email);
            return error(result, 500, "验证码发送失败，请稍后重试");
        }
    }

    /** 验证邮箱验证码并登录；邮箱未注册时返回错误，引导用户去注册。 */
    public Map<String, Object> verifyCode(String email, String code) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (!isValidEmail(email)) {
            return error(result, 400, "邮箱格式不正确");
        }
        if (code == null || code.isBlank()) {
            return error(result, 400, "验证码不能为空");
        }

        String codeError = validateCode(email, code);
        if (codeError != null) {
            return error(result, 400, codeError);
        }

        Map<String, Object> user = findUserByEmail(email);
        if (user == null) {
            return error(result, 404, "该邮箱尚未注册，请先注册");
        }
        return ok(result, "登录成功", toPublicUser(user));
    }

    /** 注册（需邮箱验证码）。若邮箱已存在但尚未设置密码，则补设密码。 */
    public Map<String, Object> register(String email, String password, String nickname, String code) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (!isValidEmail(email)) {
            return error(result, 400, "邮箱格式不正确");
        }
        if (password == null || password.length() < 6) {
            return error(result, 400, "密码长度至少 6 位");
        }
        if (code == null || code.isBlank()) {
            return error(result, 400, "验证码不能为空");
        }

        String codeError = validateCode(email, code);
        if (codeError != null) {
            return error(result, 400, codeError);
        }

        Map<String, Object> existing = findUserByEmail(email);
        String hashed = passwordEncoder.encode(password);
        if (existing == null) {
            jdbcTemplate.update("INSERT INTO user_login (email, password, nickname, permission) VALUES (?, ?, ?, ?)",
                    email, hashed, resolveNickname(nickname, email), DEFAULT_NEW_USER_PERMISSION);
            return ok(result, "注册成功", toPublicUser(findUserByEmail(email)));
        }
        if (existing.get("password") == null) {
            jdbcTemplate.update("UPDATE user_login SET password = ?, nickname = ? WHERE email = ?",
                    hashed, resolveNickname(nickname, email), email);
            return ok(result, "密码设置成功", toPublicUser(findUserByEmail(email)));
        }
        return error(result, 409, "该邮箱已注册，请直接使用密码登录");
    }

    /** 密码登录。 */
    public Map<String, Object> passwordLogin(String email, String password) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (!isValidEmail(email)) {
            return error(result, 400, "邮箱格式不正确");
        }
        if (password == null || password.isBlank()) {
            return error(result, 400, "密码不能为空");
        }

        Map<String, Object> user = findUserByEmail(email);
        if (user == null) {
            return error(result, 404, "该邮箱尚未注册");
        }
        String hashed = (String) user.get("password");
        if (hashed == null) {
            return error(result, 400, "该邮箱尚未设置密码，请使用邮箱验证码登录");
        }
        if (!passwordEncoder.matches(password, hashed)) {
            return error(result, 400, "密码错误");
        }
        return ok(result, "登录成功", toPublicUser(user));
    }

    /** 校验验证码；返回 null 表示通过（并移除验证码），否则返回错误提示。 */
    private String validateCode(String email, String code) {
        CodeEntry entry = verificationCodes.get(email);
        if (entry == null) {
            return "未找到对应的验证码，请先发送验证码";
        }
        if (System.currentTimeMillis() > entry.expiresAt()) {
            verificationCodes.remove(email);
            return "验证码已过期";
        }
        if (!entry.code().equals(code.trim())) {
            return "验证码错误";
        }
        verificationCodes.remove(email);
        return null;
    }

    /** 是否已达到验证码发送频率上限（半小时内最多 3 次）。 */
    private boolean isCodeSendLimitReached(String email) {
        List<Long> times = codeSendHistory.get(email);
        if (times == null) {
            return false;
        }
        long now = System.currentTimeMillis();
        synchronized (times) {
            times.removeIf(t -> now - t > CODE_LIMIT_WINDOW_MS);
            return times.size() >= CODE_LIMIT_MAX_SEND;
        }
    }

    /** 记录一次成功发送验证码的时间。 */
    private void recordCodeSend(String email) {
        List<Long> times = codeSendHistory.computeIfAbsent(email, k -> new ArrayList<>());
        synchronized (times) {
            times.add(System.currentTimeMillis());
        }
    }

    /** 按邮箱查询用户（含密码哈希，仅内部使用）。 */
    private Map<String, Object> findUserByEmail(String email) {
        List<Map<String, Object>> rows = jdbcTemplate.query(
                "SELECT id, email, password, nickname, permission, create_time FROM user_login WHERE email = ?",
                (rs, i) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("email", rs.getString("email"));
                    row.put("password", rs.getString("password"));
                    row.put("nickname", rs.getString("nickname"));
                    row.put("permission", rs.getInt("permission"));
                    row.put("createTime", rs.getTimestamp("create_time"));
                    return row;
                },
                email);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** 去除密码等敏感字段，构造返回给前端的用户信息。 */
    private Map<String, Object> toPublicUser(Map<String, Object> row) {
        Map<String, Object> user = new LinkedHashMap<>();
        user.put("id", row.get("id"));
        user.put("email", row.get("email"));
        user.put("nickname", row.get("nickname"));
        user.put("hasPassword", row.get("password") != null);
        user.put("permission", row.get("permission"));
        user.put("createTime", row.get("createTime"));
        return user;
    }

    /** 昵称为空时使用邮箱前缀作为默认昵称。 */
    private String resolveNickname(String nickname, String email) {
        if (nickname != null && !nickname.isBlank()) {
            return nickname.trim();
        }
        int at = email.indexOf('@');
        return at > 0 ? email.substring(0, at) : email;
    }

    private boolean isValidEmail(String email) {
        return email != null && email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    }

    private Map<String, Object> ok(Map<String, Object> response, String message) {
        response.put("success", true);
        response.put("code", 200);
        response.put("message", message);
        return response;
    }

    private Map<String, Object> ok(Map<String, Object> response, String message, Object data) {
        ok(response, message);
        response.put("data", data);
        return response;
    }

    private Map<String, Object> error(Map<String, Object> response, int code, String message) {
        response.put("success", false);
        response.put("code", code);
        response.put("message", message);
        return response;
    }

    /** 验证码及其过期时间。 */
    private record CodeEntry(String code, long expiresAt) {
    }
}
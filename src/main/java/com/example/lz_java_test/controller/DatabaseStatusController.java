package com.example.lz_java_test.controller;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/lz-api/database")
public class DatabaseStatusController {

    private static final Logger logger = LoggerFactory.getLogger(DatabaseStatusController.class);

    private final DataSource dataSource;

    public DatabaseStatusController(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> getStatus() {
        Map<String, Object> result = new LinkedHashMap<>();

        try (Connection connection = dataSource.getConnection()) {
            DatabaseMetaData metadata = connection.getMetaData();
            result.put("connected", true);
            result.put("message", "数据库连接正常");
            result.put("databaseType", metadata.getDatabaseProductName());
            result.put("databaseVersion", metadata.getDatabaseProductVersion());
            result.put("url", metadata.getURL());
            return ResponseEntity.ok(result);
        } catch (SQLException exception) {
            logger.error("数据库连接失败，状态接口无法获取连接，原因：{}", exception.getMessage(), exception);
            result.put("connected", false);
            result.put("message", "数据库连接失败");
            result.put("error", exception.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(result);
        }
    }
}

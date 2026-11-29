package com.example.lz_java_test;

import java.sql.Connection;
import java.sql.DatabaseMetaData;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.event.ApplicationFailedEvent;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class JavaTestApplication {

	private static final Logger logger = LoggerFactory.getLogger(JavaTestApplication.class);

	public static void main(String[] args) {
		SpringApplication application = new SpringApplication(JavaTestApplication.class);
		application.addListeners((ApplicationFailedEvent event) -> {
			Throwable cause = event.getException();
			while (cause != null) {
				if (cause instanceof java.sql.SQLException) {
					logger.error("数据库连接失败，原因：{}", cause.getMessage(), cause);
					break;
				}
				cause = cause.getCause();
			}
		});
		application.run(args);
	}

	@Bean
	CommandLineRunner logDatabaseConnection(DataSource dataSource) {
		return args -> {
			try (Connection connection = dataSource.getConnection()) {
				DatabaseMetaData metadata = connection.getMetaData();
				logger.info(
						"数据库连接成功，数据库类型：{}，版本：{}，地址：{}",
						metadata.getDatabaseProductName(),
						metadata.getDatabaseProductVersion(),
						metadata.getURL());
			}
		};
	}

}

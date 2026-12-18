package cn.edu.hdu.photostudio;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * LIGHT STUDIO 摄影工作室管理系统
 * 原实现：Python Flask + SQLAlchemy + SQLite + Jinja2
 * 现实现：Java 25 + Spring Boot 4 + MyBatis + MySQL + Thymeleaf（页面与样式完全沿用原版）
 */
@SpringBootApplication
@MapperScan("cn.edu.hdu.photostudio.mapper")
public class Main {
    public static void main(String[] args) {
        SpringApplication.run(Main.class, args);
    }
}

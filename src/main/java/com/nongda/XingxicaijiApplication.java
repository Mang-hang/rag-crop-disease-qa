package com.nongda;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@MapperScan("com.nongda.mapper") // 扫描mapper，你的UserMapper才能生效
public class XingxicaijiApplication {
    public static void main(String[] args) {
        SpringApplication.run(XingxicaijiApplication.class, args);
    }
}

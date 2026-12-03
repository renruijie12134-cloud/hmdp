package com.hmdp;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@MapperScan("com.hmdp.mapper")
@SpringBootApplication
// Spring Boot 启动入口，负责启动容器并启用本类声明的框架能力。
public class HmDianPingApplication {

  public static void main(String[] args) {
    SpringApplication.run(HmDianPingApplication.class, args);
  }
}

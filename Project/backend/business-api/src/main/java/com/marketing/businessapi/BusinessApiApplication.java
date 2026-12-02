/*
 * 文件职责：业务后端（business-api）的 Spring Boot 启动入口类。
 * 主要内容：通过 SpringApplication 启动应用，自动装配认证、商品目录、营销活动、知识库、内容生成等各业务模块。
 */
package com.marketing.businessapi;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class BusinessApiApplication {
    public static void main(String[] args) {
        SpringApplication.run(BusinessApiApplication.class, args);
    }
}

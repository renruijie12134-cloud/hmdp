package com.hmdp.reliability;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
@ConditionalOnProperty(
    name = "citylens.reliability.scheduling-enabled",
    havingValue = "true",
    matchIfMissing = true)
// 集中注册可靠性相关的基础配置，供后台协调与访问控制复用。
public class ReliabilityConfig {}

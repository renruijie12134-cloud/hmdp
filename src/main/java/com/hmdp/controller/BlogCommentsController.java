package com.hmdp.controller;

import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 前端控制器
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@RestController
@RequestMapping("/blog-comments")
// BlogComments HTTP 入口：接收请求参数并调用业务服务，返回统一 Result 响应。
// 路由注解决定地址和请求方式；身份由前置过滤器与拦截器准备。
public class BlogCommentsController {}

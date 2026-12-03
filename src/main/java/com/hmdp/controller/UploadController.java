package com.hmdp.controller;

import com.hmdp.dto.Result;
import com.hmdp.service.IMediaService;
import com.hmdp.utils.UserHolder;
import javax.annotation.Resource;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("upload")
// Upload HTTP 入口：接收请求参数并调用业务服务，返回统一 Result 响应。
// 路由注解决定地址和请求方式；身份由前置过滤器与拦截器准备。
public class UploadController {
  @Resource
  private IMediaService mediaService;

  @PostMapping("blog")
  public Result uploadImage(@RequestParam("file") MultipartFile image) {
    // 从当前请求线程读取已登录用户 ID，作为后续操作的身份依据。
    return mediaService.upload(image, UserHolder.getUser().getId());
  }

  @GetMapping("/blog/delete")
  public Result deleteBlogImgLegacy(@RequestParam("name") String filename) {
    // 从当前请求线程读取已登录用户 ID，作为后续操作的身份依据。
    return mediaService.delete(filename, UserHolder.getUser().getId());
  }

  @DeleteMapping("/blog")
  public Result deleteBlogImg(@RequestParam("name") String filename) {
    // 从当前请求线程读取已登录用户 ID，作为后续操作的身份依据。
    return mediaService.delete(filename, UserHolder.getUser().getId());
  }
}

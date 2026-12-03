package com.hmdp.controller;

import com.hmdp.dto.Result;
import com.hmdp.entity.Blog;
import com.hmdp.service.IBlogService;
import javax.annotation.Resource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 前端控制器
 *
 * @author 虎哥
 */
@RestController
@RequestMapping("/blog")
// Blog HTTP 入口：接收请求参数并调用业务服务，返回统一 Result 响应。
// 路由注解决定地址和请求方式；身份由前置过滤器与拦截器准备。
public class BlogController {

  @Resource
  private IBlogService blogService;

  @PostMapping
  public Result saveBlog(@RequestBody Blog blog) {
    return blogService.saveBlog(blog);
  }

  @PutMapping("/like/{id}")
  public Result likeBlog(@PathVariable("id") Long id) {
    return blogService.likeBlog(id);
  }

  @PutMapping("/like/{id}/state")
  public Result setLike(@PathVariable("id") Long id, @RequestParam boolean liked) {
    return blogService.setBlogLike(id, liked);
  }

  @GetMapping("/of/me")
  public Result queryMyBlog(@RequestParam(value = "current", defaultValue = "1") Integer current) {
    return blogService.queryMyBlog(current);
  }

  @GetMapping("/hot")
  public Result queryHotBlog(@RequestParam(value = "current", defaultValue = "1") Integer current) {
    return blogService.queryHotBlog(current);
  }

  /** CityLens 使用的按店铺查询探店笔记接口。 */
  @GetMapping("/of/shop")
  public Result queryBlogByShop(
      @RequestParam("shopId") Long shopId,
      @RequestParam(value = "current", defaultValue = "1") Integer current) {
    return blogService.queryBlogByShop(shopId, current);
  }

  /** CityLens 只读证据检索：限定店铺后按标题或正文关键词查笔记。 */
  @GetMapping("/search")
  public Result searchBlogEvidence(
      @RequestParam("shopId") Long shopId,
      @RequestParam("keyword") String keyword,
      @RequestParam(value = "current", defaultValue = "1") Integer current) {
    return blogService.searchBlogEvidence(shopId, keyword, current);
  }

  @GetMapping("/{id}")
  // 读取单篇笔记并补齐作者、点赞等展示信息。
  public Result queryBlogById(@PathVariable("id") Long id) {
    return blogService.queryBlogById(id);
  }

  @GetMapping("/likes/{id}")
  // 查询笔记点赞用户并补充用户展示资料。
  public Result queryBlogLikes(@PathVariable("id") Long id) {
    return blogService.queryBlogLikes(id);
  }

  @GetMapping("/of/user")
  public Result queryBlogByUserId(
      @RequestParam(value = "current", defaultValue = "1") Integer current,
      @RequestParam("id") Long id) {
    return blogService.queryBlogByUserId(current, id);
  }

  @GetMapping("/of/follow")
  public Result queryBlogOfFollow(
      @RequestParam("lastId") Long max,
      @RequestParam(value = "offset", defaultValue = "0") Integer offset) {
    return blogService.queryBlogOfFollow(max, offset);
  }
}

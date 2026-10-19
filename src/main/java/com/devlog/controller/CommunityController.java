package com.devlog.controller;

import com.devlog.common.Result;
import com.devlog.dto.CommunityDTO.*;
import com.devlog.service.CommunityService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class CommunityController {
    private final CommunityService service;

    @GetMapping("/statistics") public Result<?> stats() { return Result.ok(service.statistics(false)); }
    @GetMapping("/categories") public Result<?> categories() { return Result.ok(service.categoryList()); }
    @GetMapping("/archives") public Result<?> archives(@RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="24") int size) { return Result.ok(service.archives(page,size)); }
    @GetMapping("/links") public Result<?> links() { return Result.ok(service.linkList(false)); }
    @GetMapping("/moments") public Result<?> moments(@RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="10") int size) { return Result.ok(service.momentList(page,size,false)); }
    @GetMapping("/articles/{slug}/comments") public Result<?> comments(@PathVariable String slug, @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) { return Result.ok(service.commentList(slug,null,page,size,false)); }
    @PostMapping("/member/articles/{slug}/comments") public Result<?> comment(@PathVariable String slug,@Valid @RequestBody CommentInput dto) { return Result.ok("评论已提交",service.addComment(slug,dto)); }

    @GetMapping("/author/statistics") public Result<?> authorStats() { return Result.ok(service.statistics(true)); }
    @PostMapping("/author/categories") public Result<?> createCategory(@Valid @RequestBody CategoryInput dto) { return Result.ok(service.saveCategory(null,dto)); }
    @PutMapping("/author/categories/{id}") public Result<?> updateCategory(@PathVariable Long id,@Valid @RequestBody CategoryInput dto) { return Result.ok(service.saveCategory(id,dto)); }
    @DeleteMapping("/author/categories/{id}") public Result<?> deleteCategory(@PathVariable Long id) { service.deleteCategory(id); return Result.ok(); }
    @GetMapping("/author/links") public Result<?> authorLinks() { return Result.ok(service.linkList(true)); }
    @PostMapping("/author/links") public Result<?> createLink(@Valid @RequestBody LinkInput dto) { return Result.ok(service.saveLink(null,dto)); }
    @PutMapping("/author/links/{id}") public Result<?> updateLink(@PathVariable Long id,@Valid @RequestBody LinkInput dto) { return Result.ok(service.saveLink(id,dto)); }
    @DeleteMapping("/author/links/{id}") public Result<?> deleteLink(@PathVariable Long id) { service.deleteLink(id); return Result.ok(); }
    @GetMapping("/author/moments") public Result<?> authorMoments(@RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) { return Result.ok(service.momentList(page,size,true)); }
    @PostMapping("/author/moments") public Result<?> createMoment(@Valid @RequestBody MomentInput dto) { return Result.ok(service.saveMoment(null,dto)); }
    @PutMapping("/author/moments/{id}") public Result<?> updateMoment(@PathVariable Long id,@Valid @RequestBody MomentInput dto) { return Result.ok(service.saveMoment(id,dto)); }
    @DeleteMapping("/author/moments/{id}") public Result<?> deleteMoment(@PathVariable Long id) { service.deleteMoment(id); return Result.ok(); }
    @GetMapping("/author/comments") public Result<?> authorComments(@RequestParam(required=false) String status,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size) { return Result.ok(service.commentList(null,status,page,size,true)); }
    @PutMapping("/author/comments/{id}") public Result<?> moderate(@PathVariable Long id,@Valid @RequestBody ModerationInput dto) { service.moderate(id,dto); return Result.ok(); }
    @DeleteMapping("/author/comments/{id}") public Result<?> deleteComment(@PathVariable Long id) { service.deleteComment(id); return Result.ok(); }
}

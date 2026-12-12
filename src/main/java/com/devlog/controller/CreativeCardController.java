package com.devlog.controller;

import com.devlog.common.Result;
import com.devlog.dto.CreativeCardSaveDTO;
import com.devlog.entity.CreativeCard;
import com.devlog.service.CreativeCardService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/author/creative-cards")
@RequiredArgsConstructor
public class CreativeCardController {
    private final CreativeCardService service;

    @GetMapping
    public Result<List<CreativeCard>> list() {
        return Result.ok(service.list());
    }

    @PostMapping
    public Result<CreativeCard> create(@Valid @RequestBody CreativeCardSaveDTO dto) {
        return Result.ok("灵感已收好", service.create(dto));
    }

    @PutMapping("/{id}")
    public Result<CreativeCard> update(@PathVariable Long id, @Valid @RequestBody CreativeCardSaveDTO dto) {
        return Result.ok("创作卡片已更新", service.update(id, dto));
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.ok("创作卡片已移除", null);
    }
}

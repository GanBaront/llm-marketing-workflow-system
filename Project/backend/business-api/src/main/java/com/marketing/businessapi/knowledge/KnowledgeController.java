/*
 * 文件职责：知识库模块的 REST 控制器，提供资料的分页查询、详情、创建、编辑、新版本与审批动作接口（/api/v1/knowledge）。
 * 主要内容：从请求属性中取登录用户后委托 KnowledgeService，支持 SUBMIT/APPROVE/REJECT/PUBLISH/RETIRE 等版本流转动作。
 */
package com.marketing.businessapi.knowledge;

import com.marketing.businessapi.knowledge.KnowledgeModels.*;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/knowledge")
public class KnowledgeController {
    private final KnowledgeService service;

    public KnowledgeController(KnowledgeService service) { this.service = service; }

    @GetMapping
    public Page list(@RequestAttribute(value="authenticatedUserId", required=false) String user,
                     @RequestParam(required=false) Category category, @RequestParam(required=false) Status status,
                     @RequestParam(required=false) String keyword, @RequestParam(defaultValue="1") int page,
                     @RequestParam(defaultValue="20") int pageSize) {
        return service.list(user, category, status, keyword, page, pageSize);
    }

    @GetMapping("/{id}")
    public Detail detail(@RequestAttribute(value="authenticatedUserId", required=false) String user,
                         @PathVariable String id) { return service.detail(user, id); }

    @PostMapping
    public Detail create(@RequestAttribute(value="authenticatedUserId", required=false) String user,
                         @Valid @RequestBody Create request) { return service.create(user, request); }

    @PutMapping("/{id}/versions/{version}")
    public Detail edit(@RequestAttribute(value="authenticatedUserId", required=false) String user,
                       @PathVariable String id, @PathVariable int version, @Valid @RequestBody Edit request) {
        return service.edit(user, id, version, request);
    }

    @PostMapping("/{id}/versions")
    public Detail revise(@RequestAttribute(value="authenticatedUserId", required=false) String user,
                         @PathVariable String id, @Valid @RequestBody NextVersion request) {
        return service.revise(user, id, request);
    }

    @PostMapping("/{id}/versions/{version}/actions")
    public Detail act(@RequestAttribute(value="authenticatedUserId", required=false) String user,
                      @PathVariable String id, @PathVariable int version, @Valid @RequestBody Decision decision) {
        return service.act(user, id, version, decision);
    }
}

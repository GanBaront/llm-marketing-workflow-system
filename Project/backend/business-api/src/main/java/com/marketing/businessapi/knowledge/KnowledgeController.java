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

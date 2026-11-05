package com.marketing.businessapi.campaign;

import com.marketing.businessapi.campaign.CampaignModels.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/campaigns")
public class CampaignController {
    private final CampaignService service;

    public CampaignController(CampaignService service) { this.service = service; }

    @GetMapping
    public CampaignPage list(@RequestParam(required = false) String keyword,
            @RequestParam(required = false) String productId,
            @RequestParam(defaultValue = "ALL") String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        return service.list(keyword, productId, status, page, pageSize);
    }

    @GetMapping("/{campaignId}")
    public Campaign get(@PathVariable String campaignId) { return service.get(campaignId); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Campaign create(@Valid @RequestBody CampaignRequest request) { return service.create(request); }

    @PutMapping("/{campaignId}")
    public Campaign update(@PathVariable String campaignId, @Valid @RequestBody CampaignRequest request) {
        return service.update(campaignId, request);
    }
}

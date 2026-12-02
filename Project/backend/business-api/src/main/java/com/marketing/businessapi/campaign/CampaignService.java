/*
 * 文件职责：营销活动的业务服务层，负责活动的查询、创建、更新及参数校验。
 * 主要内容：校验分页参数与状态枚举、活动必须关联启用中的商品、结束时间不早于开始时间，并禁止更换已关联生成任务的活动商品，数据操作委托 CampaignRepository。
 */
package com.marketing.businessapi.campaign;

import com.marketing.businessapi.campaign.CampaignModels.*;
import com.marketing.businessapi.campaign.repository.CampaignRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.UUID;

@Service
public class CampaignService {
    private final CampaignRepository repository;

    public CampaignService(CampaignRepository repository) { this.repository = repository; }

    public CampaignPage list(String keyword, String productId, String status, int page, int pageSize) {
        validatePage(page, pageSize);
        return repository.list(clean(keyword), clean(productId), normalizeStatus(status), page, pageSize);
    }

    public Campaign get(String id) {
        Campaign campaign = repository.findById(id);
        if (campaign == null) throw notFound();
        return campaign;
    }

    @Transactional
    public Campaign create(CampaignRequest request) {
        validate(request);
        String id = "cmp_" + UUID.randomUUID().toString().replace("-", "");
        repository.insert(id, request, statusOrDefault(request.status()));
        return get(id);
    }

    @Transactional
    public Campaign update(String id, CampaignRequest request) {
        Campaign current = get(id);
        validate(request);
        if (!current.productId().equals(request.productId()) && repository.hasLinkedTasks(id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "已有生成任务关联此活动，不能更换活动商品。");
        }
        repository.update(id, request, statusOrDefault(request.status()));
        return get(id);
    }

    private void validate(CampaignRequest request) {
        if (!repository.productIsActive(request.productId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "活动必须关联一个启用中的商品。");
        }
        LocalDateTime start = request.startAt();
        LocalDateTime end = request.endAt();
        if (start != null && end != null && end.isBefore(start)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "活动结束时间不能早于开始时间。");
        }
    }

    private void validatePage(int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "分页参数无效");
        }
    }

    private String normalizeStatus(String status) {
        String value = status == null || status.isBlank() ? "ALL" : status.trim().toUpperCase(Locale.ROOT);
        if (!"ALL".equals(value) && !"DRAFT".equals(value) && !"ACTIVE".equals(value)
                && !"COMPLETED".equals(value) && !"ARCHIVED".equals(value)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "活动状态参数无效");
        }
        return value;
    }

    private String statusOrDefault(String status) { return status == null || status.isBlank() ? "DRAFT" : status; }
    private String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    private ResponseStatusException notFound() { return new ResponseStatusException(HttpStatus.NOT_FOUND, "营销活动不存在"); }
}

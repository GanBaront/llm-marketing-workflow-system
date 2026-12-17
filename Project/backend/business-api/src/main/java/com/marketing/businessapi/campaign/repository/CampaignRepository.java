/*
 * 文件职责：营销活动的数据访问层（Repository），操作 marketing_campaigns 表。
 * 主要内容：提供活动分页查询、详情、插入、更新、存在性检查及关联任务/商品状态查询；用 Jackson 将渠道列表序列化为 JSON 存储，并提供给 AI 编排的活动提示词上下文 findPromptContext。
 */
package com.marketing.businessapi.campaign.repository;

import com.marketing.businessapi.workspace.Workspace;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.marketing.businessapi.campaign.CampaignModels.*;
import com.marketing.businessapi.generation.GenerationModels.CopyTone;
import com.marketing.businessapi.generation.GenerationModels.CampaignPromptContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;

@Repository
public class CampaignRepository {
    private static final TypeReference<List<String>> CHANNELS_TYPE = new TypeReference<>() {};
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public CampaignRepository(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    public CampaignPage list(String keyword, String productId, String status, int page, int pageSize) {
        List<Object> arguments = new ArrayList<>();
        String filter = buildFilter(keyword, productId, status, arguments);
        List<Object> listArguments = new ArrayList<>(arguments);
        listArguments.add(pageSize);
        listArguments.add((long) (page - 1) * pageSize);
        List<Campaign> items = jdbc.query(selectSql() + filter
                + " ORDER BY c.updated_at DESC, c.campaign_id LIMIT ? OFFSET ?",
                (rs, row) -> mapCampaign(rs.getString("campaign_id"), rs.getString("name"),
                        rs.getString("product_id"), rs.getString("product_name"), rs.getBoolean("is_demo"),
                        rs.getString("objective"), rs.getString("target_audience"), rs.getString("channels"),
                        rs.getString("theme"), rs.getString("copy_tone"), rs.getString("requirements"),
                        rs.getString("status"), rs.getTimestamp("start_at"), rs.getTimestamp("end_at"),
                        rs.getTimestamp("created_at").toLocalDateTime(), rs.getTimestamp("updated_at").toLocalDateTime()),
                listArguments.toArray());
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM marketing_campaigns c JOIN products p"
                + " ON p.product_id = c.product_id" + filter, Long.class, arguments.toArray());
        return new CampaignPage(items, page, pageSize, total == null ? 0 : total);
    }

    public Campaign findById(String id) {
        List<Campaign> items = jdbc.query(selectSql() + " WHERE c.campaign_id = ? AND c.space_id=? AND (? IS NULL OR c.space_department=?)",
                (rs, row) -> mapCampaign(rs.getString("campaign_id"), rs.getString("name"),
                        rs.getString("product_id"), rs.getString("product_name"), rs.getBoolean("is_demo"),
                        rs.getString("objective"), rs.getString("target_audience"), rs.getString("channels"),
                        rs.getString("theme"), rs.getString("copy_tone"), rs.getString("requirements"),
                        rs.getString("status"), rs.getTimestamp("start_at"), rs.getTimestamp("end_at"),
                        rs.getTimestamp("created_at").toLocalDateTime(), rs.getTimestamp("updated_at").toLocalDateTime()), id, Workspace.key(), Workspace.limit(), Workspace.limit());
        return items.isEmpty() ? null : items.get(0);
    }

    public boolean exists(String id) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM marketing_campaigns WHERE campaign_id = ? AND space_id=? AND (? IS NULL OR space_department=?)", Integer.class, id, Workspace.key(), Workspace.limit(), Workspace.limit());
        return count != null && count > 0;
    }

    public boolean isUsableForGeneration(String id, String productId) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM marketing_campaigns
                WHERE campaign_id = ? AND product_id = ? AND space_id=? AND (? IS NULL OR space_department=?) AND status IN ('DRAFT', 'ACTIVE')
                """, Integer.class, id, productId, Workspace.key(), Workspace.limit(), Workspace.limit());
        return count != null && count > 0;
    }

    public boolean hasLinkedTasks(String id) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM generation_tasks WHERE campaign_id = ? AND space_id=? AND (? IS NULL OR space_department=?)", Integer.class, id, Workspace.key(), Workspace.limit(), Workspace.limit());
        return count != null && count > 0;
    }

    public CampaignPromptContext findPromptContext(String id) {
        Campaign campaign = findById(id);
        if (campaign == null) return null;
        return new CampaignPromptContext(campaign.id(), campaign.name(), campaign.objective(),
                campaign.targetAudience(), campaign.channels(), campaign.theme());
    }

    public boolean productIsActive(String productId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE product_id = ? AND space_id=? AND (? IS NULL OR space_department=?) AND status = 'ACTIVE'",
                Integer.class, productId, Workspace.key(), Workspace.limit(), Workspace.limit());
        return count != null && count > 0;
    }

    public void insert(String id, CampaignRequest request, String status) {
        jdbc.update("""
                INSERT INTO marketing_campaigns
                    (space_id, space_department, campaign_id, product_id, name, objective, target_audience, channels, theme,
                     copy_tone, requirements, status, start_at, end_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, Workspace.key(), Workspace.department(), id, request.productId(), request.name().trim(), request.objective().trim(),
                request.targetAudience().trim(), writeChannels(request.channels()), request.theme().trim(),
                request.copyTone().name(), blankToNull(request.requirements()), status, request.startAt(), request.endAt());
    }

    public void update(String id, CampaignRequest request, String status) {
        int changed = jdbc.update("""
                UPDATE marketing_campaigns SET product_id = ?, name = ?, objective = ?, target_audience = ?,
                    channels = ?, theme = ?, copy_tone = ?, requirements = ?, status = ?, start_at = ?, end_at = ?
                WHERE campaign_id = ? AND space_id=? AND (? IS NULL OR space_department=?)
                """, request.productId(), request.name().trim(), request.objective().trim(),
                request.targetAudience().trim(), writeChannels(request.channels()), request.theme().trim(),
                request.copyTone().name(), blankToNull(request.requirements()), status, request.startAt(), request.endAt(), id, Workspace.key(), Workspace.limit(), Workspace.limit());
        Workspace.require(changed == 1);
    }

    private String buildFilter(String keyword, String productId, String status, List<Object> arguments) {
        StringBuilder filter = new StringBuilder(" WHERE c.space_id=? AND (? IS NULL OR c.space_department=?)");
        arguments.add(Workspace.key()); arguments.add(Workspace.limit()); arguments.add(Workspace.limit());
        if (keyword != null) {
            filter.append(" AND (c.name LIKE ? OR p.name LIKE ?)");
            arguments.add("%" + keyword + "%");
            arguments.add("%" + keyword + "%");
        }
        if (productId != null) { filter.append(" AND c.product_id = ?"); arguments.add(productId); }
        if (!"ALL".equals(status)) { filter.append(" AND c.status = ?"); arguments.add(status); }
        return filter.toString();
    }

    private String selectSql() {
        return """
                SELECT c.campaign_id, c.name, c.product_id, p.name AS product_name, p.is_demo,
                    c.objective, c.target_audience, c.channels, c.theme, c.copy_tone, c.requirements,
                    c.status, c.start_at, c.end_at, c.created_at, c.updated_at
                FROM marketing_campaigns c JOIN products p ON p.product_id = c.product_id
                """;
    }

    private Campaign mapCampaign(String id, String name, String productId, String productName, boolean demo,
            String objective, String audience, String channelsJson, String theme, String copyTone,
            String requirements, String status, java.sql.Timestamp startAt, java.sql.Timestamp endAt,
            java.time.LocalDateTime createdAt, java.time.LocalDateTime updatedAt) {
        return new Campaign(id, name, productId, productName, demo, objective, audience,
                readChannels(channelsJson), theme, CopyTone.valueOf(copyTone), requirements, status,
                startAt == null ? null : startAt.toLocalDateTime(), endAt == null ? null : endAt.toLocalDateTime(),
                createdAt, updatedAt);
    }

    private String writeChannels(List<String> channels) {
        try { return objectMapper.writeValueAsString(channels); }
        catch (Exception exception) { throw new IllegalStateException("无法保存活动渠道", exception); }
    }

    private List<String> readChannels(String value) {
        try { return objectMapper.readValue(value, CHANNELS_TYPE); }
        catch (Exception exception) { throw new IllegalStateException("无法读取活动渠道", exception); }
    }

    private String blankToNull(String value) { return value == null || value.isBlank() ? null : value.trim(); }
}

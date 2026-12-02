/*
 * 文件职责：商品详情图生成模块的数据模型与常量定义。
 * 主要内容：定义 10 种出图模块用途枚举 Role（含特写标记）、出图确认稿 Brief/Shot、AI 分析方案 Plan、渲染结果 Rendered 等 record，以及最大出图张数与特写框坐标上限常量。
 */
package com.marketing.businessapi.generation.image;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.marketing.businessapi.generation.GenerationModels.ConfirmedFact;
import java.util.List;

public final class ProductImages {
    private ProductImages() {}

    /** A plan uses each module at most once, so a plan never has more shots than modules. A literal, as bean
     *  validation limits must be; a unit test keeps it equal to the number of modules. */
    public static final int MAX_SHOTS = 10;
    /** Focus boxes are in thousandths of the photo's width and height. */
    public static final int MAX_FOCUS = 1000;

    /** Purpose of one generated image; a plan uses each module at most once. The first four keep their original keys.
     *  A close-up module is shot on one framed part of the photo (the `focus`), the others on the whole product. */
    public enum Role {
        MAIN("首图主视觉", false), SELLING_POINT("核心卖点", true), SCENE("使用场景", false), DETAIL("细节特写", true),
        SPEC("规格参数", false), COMPARISON("对比示例", false), STEPS("使用步骤", false), INGREDIENTS("成分材质", true),
        BRAND_STORY("品牌故事", false), SERVICE("售后保障", false);
        public final String label;
        public final boolean closeup;
        Role(String label, boolean closeup) { this.label = label; this.closeup = closeup; }
    }

    /** The part of the photo a close-up module zooms into: `box` in thousandths of the photo's width and height
     *  as left, top, right, bottom, and the part's name. */
    public record Focus(List<Integer> box, String subject) {}
    /** One image the merchant confirmed: its purpose, the text typeset on it, the facts it may show and, for a
     *  close-up, the part of the photo it zooms into (null for the whole product). */
    public record Shot(Role role, String title, String text, List<ConfirmedFact> facts, String composition, Focus focus) {}
    /** What the merchant confirmed before generation, saved with the task so outputs can be traced back. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Brief(String productId, String productName, String referenceAssetId, String referenceUrl,
            String description, List<Shot> shots) {
        public List<Shot> shotsOrEmpty() { return shots == null ? List.of() : shots; }
    }
    public record ShotInput(Role role, String title, String text, List<String> confirmedFactIds, String composition,
            Focus focus) {}
    public record Output(Role role, String assetId, String fileUrl, String model, long durationMs,
            int width, int height) {}
    /** `description` is the merchant's own wording, e.g. "女士拖鞋"; the vision model expands it into an image prompt.
     *  `roles` are the modules the merchant selected; without them the model chooses any modules. */
    public record Draft(String productId, String referenceAssetId, List<String> confirmedFactIds, String description,
            List<Role> roles) {}
    /** The vision model's proposal; the merchant edits it into the brief before generation. */
    public record PlanShot(Role role, String title, String text, List<String> factIds, String composition, Focus focus) {}
    public record Plan(String description, String composition, List<PlanShot> shots, String model) {}
    public record Reference(String mime, byte[] bytes) {}
    public record Rendered(byte[] jpeg, String model, int width, int height) {}
}

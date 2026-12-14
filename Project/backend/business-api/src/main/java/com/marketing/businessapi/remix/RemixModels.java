/*
 * 文件职责：参考样式模块的数据模型定义。
 * 主要内容：包含链接解析请求 ParseLinkRequest、解析出的参考图列表 ParsedImages/ParsedImage、生成任务请求 RemixRequest（参考方式/类型/画幅/统一要求）及生成结果 ReplicaPhoto 等 record。
 */
package com.marketing.businessapi.remix;

import java.util.List;

public final class RemixModels {
    private RemixModels() {}

    /** The merchant-supplied product-page link; the AI service fetches and parses it. */
    public record ParseLinkRequest(String url) {}

    /** One picture the page offered, as base64 JPEG with its pixel size, ready for the preview grid. */
    public record ParsedImage(String jpeg, int width, int height, String kind) {}

    public record ParsedImages(List<ParsedImage> images) {}

    /** One replica job: the reference hot-item photo, the merchant's own product photos (1–5), how closely
     *  to follow the reference, whether the output is a main image or a detail-page picture, an optional
     *  canvas override and the merchant's unified requirements. All photos are base64 JPEGs. */
    public record RemixRequest(String reference, List<String> products, String mode, String kind,
                               String canvas, String requirements) {}

    /** The image model's replica photo, as base64 JPEG with its pixel size. */
    public record ReplicaPhoto(String jpeg, String model, int width, int height) {}
}

/*
 * 文件职责：图像工具模块的数据模型定义。
 * 主要内容：包含工作台上传的图片请求 PhotoRequest（base64 图片与 MIME 类型）和 AI 返回的编辑结果 EditedPhoto（base64 JPEG 及像素尺寸）。
 */
package com.marketing.businessapi.imagetools;

public final class ImageToolsModels {
    private ImageToolsModels() {}

    /** The workbench uploads one downscaled photo of its own, base64-encoded without the data-url prefix;
     *  the tool pages work on local files, so unlike generation there is no product or asset id here.
     *  The image model identifies the overlays or flaws itself — there is nothing to confirm in between. */
    public record PhotoRequest(String image, String mimeType) {}

    /** The image model's edited photo, as base64 JPEG with its pixel size. */
    public record EditedPhoto(String jpeg, String model, int width, int height) {}
}

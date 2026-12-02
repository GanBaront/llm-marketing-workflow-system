/*
 * 文件职责：图像工具工作台的 REST 控制器，提供去水印、产品精修与一键抠图三个图片处理接口（/api/v1/image-tools）。
 * 主要内容：对本地上传的 base64 图片做格式与 3 MB 大学校验后，转发给 AI 编排服务处理并直接返回编辑结果，不涉及商品或任务记录。
 */
package com.marketing.businessapi.imagetools;

import com.marketing.businessapi.generation.AiOrchestratorClient.AiOrchestratorException;
import com.marketing.businessapi.imagetools.ImageToolsModels.CutoutPhoto;
import com.marketing.businessapi.imagetools.ImageToolsModels.EditedPhoto;
import com.marketing.businessapi.imagetools.ImageToolsModels.PhotoRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Base64;
import java.util.Set;

/** Tool workbenches (去除水印, 产品精修, 一键抠图 …) that run on a photo the merchant picked locally, without a
 *  product record. The image model identifies the overlays or flaws itself; the workbench only uploads the photo
 *  and waits for the edited answer. */
@RestController
@RequestMapping("/api/v1/image-tools")
public class ImageToolsController {
    private static final Set<String> ACCEPTED_MIME = Set.of("image/jpeg", "image/png", "image/webp");
    /** Decoded cap; the base64 payload stays under the AI service's 4 MB internal request limit.
     *  Package-visible so the rejection test keeps the controller and the limit honest. */
    static final int MAX_IMAGE_BYTES = 3 * 1024 * 1024;
    private final ImageToolsOrchestratorClient ai;

    public ImageToolsController(ImageToolsOrchestratorClient ai) {
        this.ai = ai;
    }

    @PostMapping("/watermark-erase")
    public EditedPhoto eraseWatermarks(@RequestBody PhotoRequest request) {
        return runTool(request, ai::eraseWatermarks);
    }

    @PostMapping("/product-retouch")
    public EditedPhoto retouchProduct(@RequestBody PhotoRequest request) {
        return runTool(request, ai::retouchProduct);
    }

    @PostMapping("/cutout")
    public CutoutPhoto cutout(@RequestBody PhotoRequest request) {
        String image = validImage(request.image(), request.mimeType());
        try {
            CutoutPhoto cut = ai.cutout(image);
            if (cut.png() == null || cut.png().length() < 4 || cut.jpeg() == null || cut.jpeg().length() < 4)
                throw new AiOrchestratorException("IMAGE_INVALID", "图像服务没有返回有效图片。");
            return cut;
        } catch (AiOrchestratorException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
        }
    }

    private EditedPhoto runTool(PhotoRequest request, java.util.function.Function<String, EditedPhoto> tool) {
        String image = validImage(request.image(), request.mimeType());
        try {
            EditedPhoto edited = tool.apply(image);
            if (edited.jpeg() == null || edited.jpeg().length() < 4)
                throw new AiOrchestratorException("IMAGE_INVALID", "图像服务没有返回有效图片。");
            return edited;
        } catch (AiOrchestratorException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
        }
    }

    public static String validImage(String image, String mimeType) {
        if (image == null || image.isBlank() || image.length() > (MAX_IMAGE_BYTES / 3) * 4 + 4)
            throw bad("请上传 3 MB 以内的图片，或压缩后重试。");
        if (mimeType == null || !ACCEPTED_MIME.contains(mimeType))
            throw bad("仅支持 JPG、PNG 或 WebP 图片。");
        try {
            byte[] raw = Base64.getDecoder().decode(image);
            if (raw.length == 0 || raw.length > MAX_IMAGE_BYTES) throw bad("请上传 3 MB 以内的图片，或压缩后重试。");
        } catch (IllegalArgumentException invalid) {
            throw bad("图片内容无法解码，请重新上传。");
        }
        return image;
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}

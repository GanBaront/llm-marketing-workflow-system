package com.marketing.businessapi.imagetools;

import com.marketing.businessapi.generation.AiOrchestratorClient.AiOrchestratorException;
import com.marketing.businessapi.imagetools.ImageToolsModels.Erased;
import com.marketing.businessapi.imagetools.ImageToolsModels.EraseRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Base64;
import java.util.Set;

/** Tool workbenches (去水印 etc.) that run on a photo the merchant picked locally, without a product record.
 *  The image model identifies and erases the overlays itself; the workbench only uploads the photo. */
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
    public Erased eraseWatermarks(@RequestBody EraseRequest request) {
        String image = validImage(request.image(), request.mimeType());
        try {
            Erased erased = ai.eraseWatermarks(image);
            if (erased.jpeg() == null || erased.jpeg().length() < 4)
                throw new AiOrchestratorException("IMAGE_INVALID", "图像服务没有返回有效图片。");
            return erased;
        } catch (AiOrchestratorException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
        }
    }

    private static String validImage(String image, String mimeType) {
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

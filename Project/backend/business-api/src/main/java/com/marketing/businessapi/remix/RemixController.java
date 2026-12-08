/*
 * 文件职责：爆款复刻工作台的 REST 控制器，提供商品链接解析（/api/v1/remix/parse-link）与复刻图生成（/api/v1/remix/generate）接口。
 * 主要内容：校验链接合法性、复刻程度/类型/画幅参数及 3 MB 以内的 base64 商品图后，委托 AI 编排服务解析参考图或逐张生成复刻图。
 */
package com.marketing.businessapi.remix;

import com.marketing.businessapi.generation.AiOrchestratorClient.AiOrchestratorException;
import com.marketing.businessapi.remix.RemixModels.ParsedImages;
import com.marketing.businessapi.remix.RemixModels.RemixRequest;
import com.marketing.businessapi.remix.RemixModels.ReplicaPhoto;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.marketing.businessapi.generation.image.ImageTaskStore;
import com.marketing.businessapi.generation.image.ProductImages.Rendered;
import com.marketing.businessapi.generation.image.ProductImages.Role;
import java.util.Base64;
import java.util.Set;

/** The 爆款复刻 workbench: parse a hot item's product page into reference pictures, then replicate each
 *  selected picture with the merchant's own product photos. Each successful replica is stored with its task before delivery. */
@RestController
@RequestMapping("/api/v1/remix")
public class RemixController {
    private static final Set<String> MODES = Set.of("STYLE", "FAITHFUL");
    private static final Set<String> KINDS = Set.of("MAIN", "DETAIL");
    private static final Set<String> CANVASES = Set.of("AUTO", "SQUARE", "PORTRAIT");
    private static final int MAX_REFERENCE_IMAGES = 1;
    private static final int MAX_PRODUCT_IMAGES = 5;
    /** Decoded cap per photo; the base64 payload stays inside the AI service's request limit.
     *  Package-visible so the rejection test keeps the controller and the limit honest. */
    static final int MAX_IMAGE_BYTES = 3 * 1024 * 1024;
    private final RemixOrchestratorClient ai;

    private final ImageTaskStore store;

    public RemixController(RemixOrchestratorClient ai, ImageTaskStore store) {
        this.store = store;
        this.ai = ai;
    }

    @PostMapping("/parse-link")
    public ParsedImages parseLink(@RequestBody RemixModels.ParseLinkRequest request) {
        String url = request.url() == null ? "" : request.url().trim();
        if (!validLink(url)) throw bad("请输入有效的商品链接。");
        try {
            ParsedImages parsed = ai.parseLink(url);
            if (parsed.images() == null || parsed.images().isEmpty())
                throw new AiOrchestratorException("LINK_NO_IMAGE", "没有从链接中识别出可用的商品图片。");
            return parsed;
        } catch (AiOrchestratorException e) {
            throw serviceProblem(e);
        }
    }

    @PostMapping("/generate")
    public ReplicaPhoto generate(@RequestBody RemixRequest request) {
        validate(request);
        try {
            ReplicaPhoto replica = ai.generate(request);
            if (replica.jpeg() == null || replica.jpeg().length() < 4)
                throw new AiOrchestratorException("IMAGE_INVALID", "图像服务没有返回有效图片。");
            try {
                var output = new Rendered(Base64.getDecoder().decode(replica.jpeg()), replica.model(),
                        replica.width(), replica.height());
                store.saveReplica(Role.valueOf(request.kind()), output);
            } catch (RuntimeException e) {
                throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "复刻图保存失败，请检查存储和数据库。", e);
            }
            return replica;
        } catch (AiOrchestratorException e) {
            throw serviceProblem(e);
        }
    }

    public static void validate(RemixRequest request) {
        if (request.mode() == null || !MODES.contains(request.mode())) throw bad("复刻程度无效。");
        if (request.kind() == null || !KINDS.contains(request.kind())) throw bad("复刻类型无效。");
        if (request.canvas() == null || !CANVASES.contains(request.canvas())) throw bad("输出画幅无效。");
        if (request.requirements() != null && request.requirements().length() > 1000)
            throw bad("统一复刻要求请控制在 1000 字以内。");
        if (request.products() == null || request.products().isEmpty() || request.products().size() > MAX_PRODUCT_IMAGES)
            throw bad("请上传 1 到 5 张我的商品图。");
        validatePhotos(request.products());
        if (request.reference() == null) throw bad("请先选择复刻参考图。");
        validatePhotos(java.util.List.of(request.reference()));
    }

    /** Every photo is one downscaled base64 JPEG produced by the workbench or the link parser. */
    private static void validatePhotos(java.util.List<String> photos) {
        for (String photo : photos) {
            if (photo == null || photo.isBlank() || photo.length() > (MAX_IMAGE_BYTES / 3) * 4 + 4)
                throw bad("请上传 3 MB 以内的图片，或压缩后重试。");
            try {
                byte[] raw = Base64.getDecoder().decode(photo);
                if (raw.length == 0 || raw.length > MAX_IMAGE_BYTES) throw bad("请上传 3 MB 以内的图片，或压缩后重试。");
            } catch (IllegalArgumentException invalid) {
                throw bad("图片内容无法解码，请重新上传。");
            }
        }
    }

    private static boolean validLink(String url) {
        if (url.length() > 2048 || !(url.startsWith("http://") || url.startsWith("https://"))) return false;
        try {
            var uri = new java.net.URI(url);
            String host = uri.getHost();
            return host != null && host.contains(".") && uri.getUserInfo() == null;
        } catch (java.net.URISyntaxException invalid) {
            return false;
        }
    }

    private static ResponseStatusException serviceProblem(AiOrchestratorException e) {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}

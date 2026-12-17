/*
 * 文件职责：营销素材模块的 REST 控制器，提供素材的分页查询、上传、下载、更新与删除接口（/api/v1/materials）。
 * 主要内容：上传时校验大小（10 MB）、MIME 类型与文件魔数并存入存储目录和 marketing_assets 表；删除遇引用冲突返回冲突提示，下载按存储路径读取文件并校验路径穿越。
 */
package com.marketing.businessapi.materials;

import com.marketing.businessapi.workspace.Workspace;

import org.springframework.beans.factory.annotation.Value;
import com.marketing.businessapi.workspace.Resources;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import java.nio.file.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1/materials")
public class MaterialsController {
    private static final Set<String> ALLOWED = Set.of("image/jpeg", "image/png", "image/webp", "image/gif");
    private final JdbcTemplate jdbc;
    private final Path root;
    private final ObjectMapper json = new ObjectMapper();
    public MaterialsController(JdbcTemplate jdbc, @Value("${app.storage-dir:./storage}") String dir) {
        this.jdbc=jdbc; this.root=Path.of(dir).toAbsolutePath().normalize().resolve("materials");
    }
    public record Asset(String assetId,String name,String mediaType,String mimeType,String fileUrl,long fileSize,
                        String tags,String productId,String campaignId,String status,String createdAt,boolean editable,boolean published) {}
    public record Page(List<Asset> items,int page,int pageSize,long total) {}
    public record Update(String name,String tags,String productId,String campaignId,String status) {}

    private static final String SELECT = """
            SELECT a.*,DATE_FORMAT(a.created_at,'%Y-%m-%d %H:%i') AS created,
                   r.published_at IS NOT NULL AS published,COALESCE(r.status='APPROVED',FALSE) AS approved
            FROM marketing_assets a LEFT JOIN image_reviews r USING(asset_id)
            """;

    private Asset asset(java.sql.ResultSet row,int index) throws java.sql.SQLException {
        String id=row.getString("asset_id");
        boolean published=row.getBoolean("published");
        boolean editable=Workspace.can("material.write") && !published && !row.getBoolean("approved")
                && Resources.editable(row.getString("creator_id"))
                && (Workspace.limit()==null || Workspace.limit().equals(row.getString("space_department")));
        return new Asset(id,row.getString("name"),row.getString("media_type"),row.getString("mime_type"),
                "/api/v1/materials/"+id+"/file",row.getLong("file_size"),row.getString("tags"),
                row.getString("product_id"),row.getString("campaign_id"),row.getString("status"),
                row.getString("created"),editable,published);
    }

    @GetMapping
    public Page list(@RequestParam(defaultValue="") String keyword,@RequestParam(defaultValue="ALL") String status,
                     @RequestParam(defaultValue="") String productId,@RequestParam(defaultValue="1") int page,
                     @RequestParam(defaultValue="20") int pageSize) {
        if(page<1||pageSize<1||pageSize>100) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"分页参数无效");
        String filter="""
                WHERE a.space_id=? AND a.status IN ('ACTIVE','INACTIVE')
                  AND (?='' OR a.name LIKE CONCAT('%',?,'%')) AND (?='ALL' OR a.status=?)
                  AND (?='' OR a.product_id=?)
                """;
        Long total=jdbc.queryForObject("SELECT COUNT(*) FROM marketing_assets a "+filter,Long.class,
                Workspace.key(),keyword,keyword,status,status,productId,productId);
        var items=jdbc.query(SELECT+filter+" ORDER BY a.created_at DESC,a.asset_id LIMIT ? OFFSET ?",this::asset,
                Workspace.key(),keyword,keyword,status,status,productId,productId,pageSize,(long)(page-1)*pageSize);
        return new Page(items,page,pageSize,total==null?0:total);
    }

    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public Asset upload(@RequestParam MultipartFile file,@RequestParam String name,@RequestParam(defaultValue="[]") String tags,@RequestParam(required=false) String productId,@RequestParam(required=false) String campaignId,@RequestParam(defaultValue="false") boolean workflowInput) {
        if(file.isEmpty()||file.getSize()>10*1024*1024) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"文件不能为空且不能超过 10 MB");
        if(name==null||name.isBlank()||name.length()>200) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"素材名称不能为空且不能超过 200 字");
        String mime=file.getContentType(); if(!ALLOWED.contains(mime)||!validImageSignature(file,mime)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"文件内容与支持的图片格式不匹配");
        validateTags(tags);
        Resources.references(jdbc,productId,campaignId);
        if (workflowInput) Workspace.require(Workspace.can("workflow.write"));
        String id="ast_"+UUID.randomUUID().toString().replace("-","").substring(0,16); String ext=switch(mime){case "image/jpeg"->"jpg";case "image/png"->"png";case "image/webp"->"webp";default->"gif";};
        try { Files.createDirectories(root); Path target=root.resolve(id+"."+ext).normalize(); if(!target.startsWith(root)) throw new SecurityException(); file.transferTo(target); }
        catch(Exception e){ throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"素材文件保存失败"); }
        try {
            jdbc.update("""
                    INSERT INTO marketing_assets(space_id,space_department,creator_id,asset_id,name,media_type,
                            mime_type,file_path,file_size,tags,product_id,campaign_id,status)
                    VALUES(?,?,?,?,?,'IMAGE',?,?,?,?,?,?,?)
                    """,Workspace.key(),Workspace.department(),Workspace.user(),id,name.trim(),mime,id+"."+ext,
                    file.getSize(),tags,productId,campaignId,workflowInput?"WORKFLOW_INPUT":"ACTIVE");
        } catch(RuntimeException e) {
            try { Files.deleteIfExists(root.resolve(id+"."+ext)); } catch(Exception cleanup) { e.addSuppressed(cleanup); }
            throw e;
        }
        return jdbc.queryForObject(SELECT+" WHERE a.asset_id=? AND a.space_id=?",this::asset,id,Workspace.key());
    }

    @GetMapping("/{id}/file") public ResponseEntity<byte[]> file(@PathVariable String id) {
        var paths = jdbc.queryForList("""
                SELECT IF(status='DELETED',NULL,file_path) FROM marketing_assets
                WHERE asset_id=? AND space_id=? AND (status NOT IN ('WORKFLOW_INPUT','WORKFLOW_PREVIEW')
                    OR creator_id=? OR (? AND (? IS NULL OR space_department=?)))
                """,String.class,id,Workspace.key(),Workspace.user(),Workspace.can("workflow.read") && !Workspace.ownTasksOnly(),
                Workspace.limit(),Workspace.limit());
        if (paths.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"素材不存在");
        String path = paths.getFirst();
        if (path == null) throw new ResponseStatusException(HttpStatus.GONE,"素材已删除");
        Path file=root.resolve(path).normalize(); if(!file.startsWith(root)||!Files.exists(file)) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"素材文件不存在");
        try {
            byte[] bytes = Files.readAllBytes(file);
            // Older workflow previews can contain PNG bytes under a .jpg filename.
            var format = ImageFormat.detect(bytes);
            var type = format == null ? MediaType.APPLICATION_OCTET_STREAM : MediaType.parseMediaType(format.mime());
            return ResponseEntity.ok().contentType(type).body(bytes);
        }
        catch(Exception e){ throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"素材文件读取失败"); }
    }
    @PutMapping("/{id}") public void update(@PathVariable String id,@RequestBody Update update) {
        if(update.name()==null||update.name().isBlank()||!List.of("ACTIVE","INACTIVE").contains(update.status())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"素材名称或状态无效");
        validateTags(update.tags());
        Resources.references(jdbc,update.productId(),update.campaignId());
        int n=jdbc.update("""
                UPDATE marketing_assets SET name=?,tags=?,product_id=?,campaign_id=?,status=?
                WHERE asset_id=? AND space_id=? AND status IN ('ACTIVE','INACTIVE')
                  AND NOT EXISTS (SELECT 1 FROM image_reviews WHERE asset_id=? AND (status='APPROVED' OR published_at IS NOT NULL))
                """, update.name().trim(),update.tags(),update.productId(),update.campaignId(),update.status(),id,Workspace.key(),id);
        if(n==0) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"素材不存在");
    }
    @org.springframework.transaction.annotation.Transactional
    @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String id) {
        if (!MaterialFiles.delete(jdbc, root, id)) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"素材不存在");
    }
    private void validateTags(String tags) {
        try { if(tags==null||!json.readTree(tags).isArray()) throw new IllegalArgumentException(); }
        catch(Exception e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"标签必须是 JSON 数组"); }
    }
    private boolean validImageSignature(MultipartFile file,String mime) {
        try {
            var format = ImageFormat.detect(file.getBytes());
            return format != null && format.mime().equals(mime);
        } catch(Exception e) { return false; }
    }
}

/*
 * 文件职责：营销素材模块的 REST 控制器，提供素材的分页查询、上传、下载、更新与删除接口（/api/v1/materials）。
 * 主要内容：上传时校验大小（10 MB）、MIME 类型与文件魔数并存入存储目录和 marketing_assets 表；删除遇引用冲突返回冲突提示，下载按存储路径读取文件并校验路径穿越。
 */
package com.marketing.businessapi.materials;

import org.springframework.beans.factory.annotation.Value;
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
    public record Asset(String assetId,String name,String mediaType,String mimeType,String fileUrl,long fileSize,String tags,String productId,String campaignId,String status,String createdAt) {}
    public record Page(List<Asset> items,int page,int pageSize,long total) {}
    public record Update(String name,String tags,String productId,String campaignId,String status) {}
    @GetMapping public Page list(@RequestParam(defaultValue="") String keyword,@RequestParam(defaultValue="ALL") String status,@RequestParam(defaultValue="") String productId,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int pageSize) {
        if(page<1||pageSize<1||pageSize>100) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"分页参数无效");
        String filter=" WHERE a.status NOT IN ('WORKFLOW_INPUT','WORKFLOW_PREVIEW') AND (?='' OR a.name LIKE CONCAT('%',?,'%')) AND (?='ALL' OR a.status=?) AND (?='' OR a.product_id=?)";
        Long total=jdbc.queryForObject("SELECT COUNT(*) FROM marketing_assets a"+filter,Long.class,keyword,keyword,status,status,productId,productId);
        var items=jdbc.query("SELECT asset_id,name,media_type,mime_type,file_path,file_size,tags,product_id,campaign_id,status,DATE_FORMAT(created_at,'%Y-%m-%d %H:%i') created_at FROM marketing_assets a"+filter+" ORDER BY created_at DESC LIMIT ? OFFSET ?",(rs,n)->new Asset(rs.getString("asset_id"),rs.getString("name"),rs.getString("media_type"),rs.getString("mime_type"),"/api/v1/materials/"+rs.getString("asset_id")+"/file",rs.getLong("file_size"),rs.getString("tags"),rs.getString("product_id"),rs.getString("campaign_id"),rs.getString("status"),rs.getString("created_at")),keyword,keyword,status,status,productId,productId,pageSize,(page-1)*pageSize);
        return new Page(items,page,pageSize,total==null?0:total);
    }
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public Asset upload(@RequestParam MultipartFile file,@RequestParam String name,@RequestParam(defaultValue="[]") String tags,@RequestParam(required=false) String productId,@RequestParam(required=false) String campaignId,@RequestParam(defaultValue="false") boolean workflowInput) {
        if(file.isEmpty()||file.getSize()>10*1024*1024) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"文件不能为空且不能超过 10 MB");
        if(name==null||name.isBlank()||name.length()>200) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"素材名称不能为空且不能超过 200 字");
        String mime=file.getContentType(); if(!ALLOWED.contains(mime)||!validImageSignature(file,mime)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"文件内容与支持的图片格式不匹配");
        validateTags(tags);
        String id="ast_"+UUID.randomUUID().toString().replace("-","").substring(0,16); String ext=switch(mime){case "image/jpeg"->"jpg";case "image/png"->"png";case "image/webp"->"webp";default->"gif";};
        try { Files.createDirectories(root); Path target=root.resolve(id+"."+ext).normalize(); if(!target.startsWith(root)) throw new SecurityException(); file.transferTo(target); }
        catch(Exception e){ throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"素材文件保存失败"); }
        try { jdbc.update("INSERT INTO marketing_assets(asset_id,name,media_type,mime_type,file_path,file_size,tags,product_id,campaign_id,status) VALUES(?,?,?,?,?,?,?,?,?,?)",id,name.trim(),"IMAGE",mime,id+"."+ext,file.getSize(),tags,productId,campaignId,workflowInput?"WORKFLOW_INPUT":"ACTIVE"); }
        catch(RuntimeException e) { try { Files.deleteIfExists(root.resolve(id+"."+ext)); } catch(Exception ignored) { } throw e; }
        return jdbc.queryForObject("SELECT asset_id,name,media_type,mime_type,file_path,file_size,tags,product_id,campaign_id,status,DATE_FORMAT(created_at,'%Y-%m-%d %H:%i') created_at FROM marketing_assets WHERE asset_id=?",(rs,n)->new Asset(id,rs.getString("name"),"IMAGE",mime,"/api/v1/materials/"+id+"/file",file.getSize(),tags,productId,campaignId,rs.getString("status"),rs.getString("created_at")),id);
    }
    @GetMapping("/{id}/file") public ResponseEntity<byte[]> file(@PathVariable String id) {
        String path=jdbc.queryForObject("SELECT file_path FROM marketing_assets WHERE asset_id=?",String.class,id);
        Path file=root.resolve(path).normalize(); if(!file.startsWith(root)||!Files.exists(file)) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"素材文件不存在");
        try { String mime=Files.probeContentType(file); return ResponseEntity.ok().contentType(MediaType.parseMediaType(mime==null?"application/octet-stream":mime)).body(Files.readAllBytes(file)); }
        catch(Exception e){ throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"素材文件读取失败"); }
    }
    @PutMapping("/{id}") public void update(@PathVariable String id,@RequestBody Update update) {
        if(update.name()==null||update.name().isBlank()||!List.of("ACTIVE","INACTIVE").contains(update.status())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"素材名称或状态无效");
        validateTags(update.tags());
        int n=jdbc.update("UPDATE marketing_assets SET name=?,tags=?,product_id=?,campaign_id=?,status=? WHERE asset_id=?",update.name().trim(),update.tags(),update.productId(),update.campaignId(),update.status(),id);
        if(n==0) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"素材不存在");
    }
    @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String id) {
        String stored=jdbc.query("SELECT file_path FROM marketing_assets WHERE asset_id=?",rs->rs.next()?rs.getString(1):null,id);
        if(stored==null) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"素材不存在");
        Path file=root.resolve(stored).normalize();
        if(!file.startsWith(root)) throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"素材文件路径无效");
        Long linked = jdbc.queryForObject("SELECT COUNT(*) FROM generation_candidates WHERE image_url=?",
                Long.class, "/api/v1/materials/" + id + "/file");
        if (linked != null && linked > 0)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"素材已被任务引用，可停用并保留历史记录。");
        int removed;
        try { removed=jdbc.update("DELETE FROM marketing_assets WHERE asset_id=?",id); }
        catch (org.springframework.dao.DataIntegrityViolationException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"素材已被任务引用，可停用并保留历史记录。");
        }
        if(removed==0) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"素材不存在");
        try { Files.deleteIfExists(file); }
        catch(Exception e) { throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"素材记录已删除，但文件清理失败，请检查存储目录"); }
    }
    private void validateTags(String tags) {
        try { if(tags==null||!json.readTree(tags).isArray()) throw new IllegalArgumentException(); }
        catch(Exception e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"标签必须是 JSON 数组"); }
    }
    private boolean validImageSignature(MultipartFile file,String mime) {
        try {
            byte[] b=file.getBytes();
            return switch(mime) {
                case "image/jpeg" -> b.length>2 && (b[0]&255)==255 && (b[1]&255)==216;
                case "image/png" -> b.length>8 && (b[0]&255)==137 && b[1]=='P' && b[2]=='N' && b[3]=='G';
                case "image/gif" -> b.length>6 && b[0]=='G' && b[1]=='I' && b[2]=='F';
                case "image/webp" -> b.length>12 && b[0]=='R' && b[1]=='I' && b[2]=='F' && b[3]=='F' && b[8]=='W' && b[9]=='E' && b[10]=='B' && b[11]=='P';
                default -> false;
            };
        } catch(Exception e) { return false; }
    }
}

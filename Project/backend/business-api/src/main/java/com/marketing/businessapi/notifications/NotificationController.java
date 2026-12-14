package com.marketing.businessapi.notifications;

import com.marketing.businessapi.workflow.ProjectController;
import org.springframework.transaction.annotation.Transactional;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {
    private final Inbox inbox;
    private final ProjectController projects;
    NotificationController(Inbox inbox, ProjectController projects) {
        this.inbox=inbox;
        this.projects=projects;
    }

    @GetMapping
    @Transactional(readOnly=true)
    Inbox.Page list(@RequestAttribute("authenticatedUserId") String user,
                    @RequestParam(defaultValue="0") long before, @RequestParam(defaultValue="") String kind,
                    @RequestParam(defaultValue="false") boolean unread) {
        return inbox.page(user,before,kind,unread);
    }

    @PutMapping("/read")
    void read(@RequestAttribute("authenticatedUserId") String user, @RequestParam long id,
              @RequestParam(defaultValue="false") boolean all) {
        inbox.db.update("UPDATE app_notifications SET read_at=NOW(3) WHERE owner_id=? AND read_at IS NULL AND id"
                +(all?"<=?":"=?"),user,id);
    }

    record Preference(@NotBlank @Pattern(regexp="[A-Z_]{1,24}") String kind, boolean muted) {}
    @PutMapping("/preference")
    void preference(@RequestAttribute("authenticatedUserId") String user,@Valid @RequestBody Preference pref) {
        inbox.db.update(pref.muted() ?
                "INSERT INTO notification_mutes(owner_id,kind) VALUES(?,?) ON DUPLICATE KEY UPDATE kind=kind" :
                "DELETE FROM notification_mutes WHERE owner_id=? AND kind=?",user,pref.kind());
    }

    record Report(@NotNull UUID run, @NotNull UUID project, @NotNull @Pattern(regexp="all|batch|single") String scope,
                  @Min(0) @Max(10000) int success, @Min(0) @Max(10000) int failed, UUID node) {}
    @PostMapping("/workflow")
    void workflow(@RequestAttribute("authenticatedUserId") String user,@Valid @RequestBody Report r) {
        var p=projects.get(user,r.project().toString());
        boolean failure=r.failed()>0;
        if (!failure && (r.scope().equals("single") || r.success()==0)) return;
        String kind=failure ? r.success()>0?"FLOW_PARTIAL":"FLOW_FAILED" : r.scope().equals("batch")?"FLOW_BATCH":"FLOW_DONE";
        String title=switch(kind) {
            case "FLOW_BATCH" -> "所选节点运行完成";
            case "FLOW_FAILED" -> "工作流节点运行失败";
            case "FLOW_PARTIAL" -> "工作流部分完成";
            default -> "工作流运行完成";
        };
        String nodeTitle="";
        if (failure && r.node()!=null) {
            for (var node:p.board().path("nodes")) {
                if (!r.node().toString().equals(node.path("id").asText())) continue;
                nodeTitle=switch(node.path("kind").asText()) {
                    case "copy" -> "宣传文案";
                    case "details" -> "商品图";
                    case "remix" -> "参考样式";
                    case "cutout" -> "智能抠图";
                    case "watermark" -> "去除水印";
                    case "retouch" -> "产品精修";
                    case "background" -> "换背景";
                    default -> "";
                };
            }
        }
        inbox.send(user,"flow:"+r.run(),kind,title,"「"+p.name()+"」"+(nodeTitle.isEmpty()?"":nodeTitle+"未完成。")+"完成 "+r.success()+" 个节点"
                +(failure?"，"+r.failed()+" 个未完成，点击定位":""),
                "/workflows/"+p.id()+(r.node()==null?"":"?node="+r.node()),failure);
    }
}
